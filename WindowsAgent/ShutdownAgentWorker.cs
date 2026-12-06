using System.Diagnostics;
using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;

namespace RubikaPcAgent;

internal sealed class ShutdownAgentWorker : BackgroundService
{
    private const int MaxBodyBytes = 4096;
    private readonly ILogger<ShutdownAgentWorker> _logger;
    private readonly string _apiKey;
    private readonly string _deviceId;
    private readonly string _allowedSubnet;
    private readonly int _port;
    private readonly HttpListener _listener = new();
    private readonly SemaphoreSlim _concurrency = new(8, 8);

    public ShutdownAgentWorker(IConfiguration configuration, ILogger<ShutdownAgentWorker> logger)
    {
        _logger = logger;
        _apiKey = configuration["Agent:ApiKey"] ?? string.Empty;
        _deviceId = (configuration["Agent:DeviceId"] ?? string.Empty).Trim().ToUpperInvariant();
        _allowedSubnet = configuration["Agent:AllowedSubnet"] ?? "192.168.1.0/24";
        _port = int.TryParse(configuration["Agent:Port"], out int port) ? port : 8765;

        if (_apiKey.Length < 32)
            throw new InvalidOperationException("Agent:ApiKey must contain at least 32 characters.");
        if (_deviceId is not ("LAPTOP_LENOVO" or "LENOVO_PC" or "HP_PC"))
            throw new InvalidOperationException("Agent:DeviceId must be LAPTOP_LENOVO, LENOVO_PC, or HP_PC.");
        if (!TryParseCidr(_allowedSubnet, out _, out _))
            throw new InvalidOperationException("Agent:AllowedSubnet is not a valid IPv4 CIDR.");
    }

    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        string prefix = $"http://+:{_port}/";
        _listener.Prefixes.Add(prefix);
        _listener.Start();
        _logger.LogInformation("Rubika PC Agent started for {DeviceId} on TCP port {Port}; allowed subnet {Subnet}",
            _deviceId, _port, _allowedSubnet);

        using CancellationTokenRegistration registration = stoppingToken.Register(() =>
        {
            try { _listener.Close(); } catch { }
        });

        while (!stoppingToken.IsCancellationRequested)
        {
            HttpListenerContext context;
            try
            {
                context = await _listener.GetContextAsync();
            }
            catch (Exception ex) when (stoppingToken.IsCancellationRequested || ex is HttpListenerException or ObjectDisposedException)
            {
                break;
            }

            if (!_concurrency.Wait(0))
            {
                await WriteJsonAsync(context.Response, 503, new
                {
                    status = "busy",
                    message = "Too many concurrent requests."
                });
                context.Response.Close();
                continue;
            }

            _ = Task.Run(async () =>
            {
                try { await HandleRequestAsync(context, stoppingToken); }
                catch (Exception ex) { _logger.LogError(ex, "Unhandled request error"); }
                finally
                {
                    try { context.Response.Close(); } catch { }
                    _concurrency.Release();
                }
            }, CancellationToken.None);
        }

        _logger.LogInformation("Rubika PC Agent stopped.");
    }

    private async Task HandleRequestAsync(HttpListenerContext context, CancellationToken token)
    {
        HttpListenerRequest request = context.Request;
        string path = (request.Url?.AbsolutePath ?? "/").TrimEnd('/').ToLowerInvariant();
        IPAddress? remote = request.RemoteEndPoint?.Address;

        if (remote is null || (!IPAddress.IsLoopback(remote) && !IsInAllowedSubnet(remote, _allowedSubnet)))
        {
            await WriteJsonAsync(context.Response, 403, new { status = "forbidden", message = "Client is outside the configured LAN subnet." });
            return;
        }

        if (!IsValidKey(request.Headers["X-PC-Command-Key"]))
        {
            await WriteJsonAsync(context.Response, 401, new { status = "unauthorized", message = "Invalid command key." });
            return;
        }

        if (request.HttpMethod == "GET" && path == "/api/health")
        {
            await WriteJsonAsync(context.Response, 200, new
            {
                status = "ok",
                deviceId = _deviceId,
                computerName = Environment.MachineName,
                port = _port
            });
            return;
        }

        if (request.HttpMethod != "POST")
        {
            await WriteJsonAsync(context.Response, 405, new { status = "method_not_allowed" });
            return;
        }

        if (request.ContentLength64 > MaxBodyBytes)
        {
            await WriteJsonAsync(context.Response, 413, new { status = "body_too_large" });
            return;
        }

        string body;
        using (var reader = new StreamReader(request.InputStream, request.ContentEncoding ?? Encoding.UTF8, false, 1024, leaveOpen: true))
            body = await reader.ReadToEndAsync(token);

        string requestedDevice;
        int delaySeconds = 30;
        try
        {
            using JsonDocument document = JsonDocument.Parse(string.IsNullOrWhiteSpace(body) ? "{}" : body);
            JsonElement root = document.RootElement;
            requestedDevice = root.TryGetProperty("deviceId", out JsonElement id)
                ? (id.GetString() ?? string.Empty).Trim().ToUpperInvariant()
                : string.Empty;
            if (root.TryGetProperty("delaySeconds", out JsonElement delay) && delay.TryGetInt32(out int parsed))
                delaySeconds = parsed;
        }
        catch (JsonException)
        {
            await WriteJsonAsync(context.Response, 400, new { status = "bad_json" });
            return;
        }

        if (!string.Equals(requestedDevice, _deviceId, StringComparison.Ordinal))
        {
            _logger.LogWarning("Rejected target mismatch: request {RequestedDevice}; this agent {DeviceId}", requestedDevice, _deviceId);
            await WriteJsonAsync(context.Response, 403, new { status = "wrong_device", deviceId = _deviceId });
            return;
        }

        if (path == "/api/shutdown")
        {
            delaySeconds = Math.Clamp(delaySeconds, 15, 300);
            ProcessResult result = await RunShutdownAsync(shutdown: true, delaySeconds);
            if (result.ExitCode == 0)
            {
                _logger.LogWarning("Shutdown scheduled for {DeviceId} in {DelaySeconds} seconds; request from {Remote}",
                    _deviceId, delaySeconds, remote);
                await WriteJsonAsync(context.Response, 200, new
                {
                    status = "scheduled",
                    deviceId = _deviceId,
                    delaySeconds,
                    message = "Shutdown was scheduled."
                });
            }
            else
            {
                _logger.LogError("shutdown.exe failed for {DeviceId}: {Error}", _deviceId, result.Error);
                await WriteJsonAsync(context.Response, 500, new { status = "error", message = result.Error });
            }
            return;
        }

        if (path == "/api/cancel")
        {
            ProcessResult result = await RunShutdownAsync(shutdown: false, 0);
            bool cancelled = result.ExitCode == 0;
            _logger.LogInformation("Shutdown cancellation requested for {DeviceId}; success={Success}", _deviceId, cancelled);
            await WriteJsonAsync(context.Response, cancelled ? 200 : 409, new
            {
                status = cancelled ? "cancelled" : "nothing_to_cancel",
                deviceId = _deviceId,
                message = cancelled ? "Pending shutdown cancelled." : "No pending shutdown was found."
            });
            return;
        }

        await WriteJsonAsync(context.Response, 404, new { status = "not_found" });
    }

    private bool IsValidKey(string? supplied)
    {
        if (string.IsNullOrEmpty(supplied)) return false;
        byte[] expected = Encoding.UTF8.GetBytes(_apiKey);
        byte[] actual = Encoding.UTF8.GetBytes(supplied);
        return expected.Length == actual.Length && CryptographicOperations.FixedTimeEquals(expected, actual);
    }

    private static async Task<ProcessResult> RunShutdownAsync(bool shutdown, int delaySeconds)
    {
        string systemShutdown = Path.Combine(Environment.SystemDirectory, "shutdown.exe");
        var startInfo = new ProcessStartInfo
        {
            FileName = systemShutdown,
            UseShellExecute = false,
            CreateNoWindow = true,
            WindowStyle = ProcessWindowStyle.Hidden
        };

        if (shutdown)
        {
            startInfo.ArgumentList.Add("/s");
            startInfo.ArgumentList.Add("/t");
            startInfo.ArgumentList.Add(delaySeconds.ToString());
            startInfo.ArgumentList.Add("/c");
            startInfo.ArgumentList.Add("Scheduled by local Rubika PC Agent");
        }
        else
        {
            startInfo.ArgumentList.Add("/a");
        }

        try
        {
            using Process? process = Process.Start(startInfo);
            if (process is null) return new ProcessResult(-1, "Could not start shutdown.exe.");
            await process.WaitForExitAsync();
            string error = process.ExitCode == 0 ? string.Empty : $"shutdown.exe returned exit code {process.ExitCode}.";
            return new ProcessResult(process.ExitCode, error);
        }
        catch (Exception ex)
        {
            return new ProcessResult(-1, ex.Message);
        }
    }

    private static bool IsInAllowedSubnet(IPAddress address, string cidr)
    {
        if (address.IsIPv4MappedToIPv6) address = address.MapToIPv4();
        if (!TryParseCidr(cidr, out byte[]? network, out int prefix) || address.AddressFamily != AddressFamily.InterNetwork)
            return false;

        byte[] ip = address.GetAddressBytes();
        int fullBytes = prefix / 8;
        int remainingBits = prefix % 8;
        for (int i = 0; i < fullBytes; i++)
            if (ip[i] != network![i]) return false;
        if (remainingBits > 0)
        {
            int mask = 0xFF << (8 - remainingBits);
            if ((ip[fullBytes] & mask) != (network![fullBytes] & mask)) return false;
        }
        return true;
    }

    private static bool TryParseCidr(string cidr, out byte[]? network, out int prefix)
    {
        network = null;
        prefix = 0;
        string[] parts = cidr.Split('/');
        if (parts.Length != 2 || !IPAddress.TryParse(parts[0], out IPAddress? ip) ||
            ip.AddressFamily != AddressFamily.InterNetwork || !int.TryParse(parts[1], out prefix) || prefix is < 0 or > 32)
            return false;
        network = ip.GetAddressBytes();
        return true;
    }

    private static async Task WriteJsonAsync(HttpListenerResponse response, int statusCode, object value)
    {
        byte[] bytes = JsonSerializer.SerializeToUtf8Bytes(value);
        response.StatusCode = statusCode;
        response.ContentType = "application/json; charset=utf-8";
        response.ContentLength64 = bytes.Length;
        response.Headers["Cache-Control"] = "no-store";
        try { await response.OutputStream.WriteAsync(bytes.AsMemory(0, bytes.Length)); }
        catch (IOException) { }
    }

    private sealed record ProcessResult(int ExitCode, string Error);
}
