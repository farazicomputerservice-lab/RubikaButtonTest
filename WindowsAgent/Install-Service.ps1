param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('LAPTOP_LENOVO', 'LENOVO_PC', 'HP_PC')]
    [string]$DeviceId
)

$ErrorActionPreference = 'Stop'
$serviceName = 'RubikaPcAgent'
$displayName = 'Rubika PC Shutdown Agent'
$port = 8765
$allowedSubnet = '192.168.1.0/24'
$publish = Join-Path $PSScriptRoot 'publish'
$exe = Join-Path $publish 'RubikaPcAgent.exe'

$principal = New-Object Security.Principal.WindowsPrincipal([Security.Principal.WindowsIdentity]::GetCurrent())
if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    throw 'PowerShell must be started as Administrator.'
}
if (-not (Test-Path $exe)) {
    throw 'publish\RubikaPcAgent.exe was not found. Run Build-Publish.ps1 once on a PC with .NET 8 SDK, then copy the publish folder to this PC.'
}

$secureKey = Read-Host 'Paste the same 32-byte shared key configured in Wemos PC_COMMAND_KEY' -AsSecureString
$ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secureKey)
try { $apiKey = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr) }
finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr) }
if ([string]::IsNullOrWhiteSpace($apiKey) -or $apiKey.Length -lt 40) {
    throw 'The shared key is missing or too short. Generate a 32-byte Base64 key with Generate-Key.ps1.'
}

$programDir = Join-Path $env:ProgramFiles 'RubikaPcAgent'
$dataDir = Join-Path $env:ProgramData 'RubikaPcAgent'
New-Item -ItemType Directory -Path $programDir -Force | Out-Null
New-Item -ItemType Directory -Path $dataDir -Force | Out-Null
Copy-Item -Path (Join-Path $publish '*') -Destination $programDir -Recurse -Force

$config = [ordered]@{
    Agent = [ordered]@{
        ApiKey = $apiKey
        DeviceId = $DeviceId
        Port = $port
        AllowedSubnet = $allowedSubnet
    }
}
$configPath = Join-Path $dataDir 'appsettings.json'
$config | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $configPath -Encoding UTF8

# Restrict the secret-bearing configuration to SYSTEM and local Administrators.
& icacls.exe $dataDir /inheritance:r /grant:r '*S-1-5-18:(OI)(CI)F' '*S-1-5-32-544:(OI)(CI)F' | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Could not secure the ProgramData configuration ACL.' }

# Register HTTP.sys URL namespace for the LocalSystem service.
& netsh.exe http delete urlacl url="http://+:$port/" 2>$null | Out-Null
& netsh.exe http add urlacl url="http://+:$port/" user='NT AUTHORITY\SYSTEM' | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Could not reserve the HTTP URL. Check that port 8765 is not reserved by another app.' }

# Restrict the inbound port to this home LAN only.
Get-NetFirewallRule -DisplayName $displayName -ErrorAction SilentlyContinue | Remove-NetFirewallRule
New-NetFirewallRule -DisplayName $displayName -Direction Inbound -Action Allow -Protocol TCP -LocalPort $port -RemoteAddress $allowedSubnet -Profile Any | Out-Null

$existing = Get-Service -Name $serviceName -ErrorAction SilentlyContinue
if ($existing) {
    if ($existing.Status -ne 'Stopped') { Stop-Service -Name $serviceName -Force -ErrorAction SilentlyContinue }
    & sc.exe delete $serviceName | Out-Null
    Start-Sleep -Seconds 2
}

$binary = Join-Path $programDir 'RubikaPcAgent.exe'
New-Service -Name $serviceName -BinaryPathName ('"' + $binary + '"') -DisplayName $displayName -Description "LAN-only authenticated shutdown/cancel receiver for $DeviceId" -StartupType Automatic | Out-Null
& sc.exe failure $serviceName reset= 86400 actions= restart/5000/restart/5000/restart/15000 | Out-Null
Start-Service -Name $serviceName
Start-Sleep -Seconds 2
$svc = Get-Service -Name $serviceName
if ($svc.Status -ne 'Running') { throw "Service failed to start. Current state: $($svc.Status). Check Event Viewer -> Windows Logs -> Application." }

Write-Host ''
Write-Host "Installed successfully: $displayName" -ForegroundColor Green
Write-Host "Device ID: $DeviceId"
Write-Host "Listening port: TCP $port"
Write-Host "Allowed source subnet: $allowedSubnet"
Write-Host 'The same shared key must be configured in Wemos PC_COMMAND_KEY.'
Write-Host 'The service accepts only authenticated shutdown/cancel requests for its configured DeviceId.'
