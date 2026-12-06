using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Hosting;

namespace RubikaPcAgent;

internal static class Program
{
    public static async Task Main(string[] args)
    {
        string configPath = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.CommonApplicationData),
            "RubikaPcAgent",
            "appsettings.json");

        IHost host = Host.CreateDefaultBuilder(args)
            .ConfigureAppConfiguration((_, configuration) =>
            {
                configuration.AddJsonFile(configPath, optional: false, reloadOnChange: false);
            })
            .UseWindowsService(options =>
            {
                options.ServiceName = "Rubika PC Shutdown Agent";
            })
            .ConfigureServices((context, services) =>
            {
                services.AddHostedService<ShutdownAgentWorker>();
            })
            .Build();

        await host.RunAsync();
    }
}
