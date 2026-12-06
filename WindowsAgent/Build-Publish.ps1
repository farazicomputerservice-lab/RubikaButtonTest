$ErrorActionPreference = 'Stop'
$project = Join-Path $PSScriptRoot 'RubikaPcAgent.csproj'
$publish = Join-Path $PSScriptRoot 'publish'

if (-not (Get-Command dotnet -ErrorAction SilentlyContinue)) {
    throw '.NET 8 SDK is required on the computer used to build the service.'
}

$version = (& dotnet --version).Trim()
if (-not $version.StartsWith('8.')) {
    Write-Warning "Detected .NET SDK $version. The project targets .NET 8; install the .NET 8 SDK if publishing fails."
}

if (Test-Path $publish) { Remove-Item $publish -Recurse -Force }
New-Item -ItemType Directory -Path $publish | Out-Null

& dotnet publish $project -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -o $publish
if ($LASTEXITCODE -ne 0) { throw 'dotnet publish failed.' }

Write-Host ''
Write-Host 'Publish succeeded.' -ForegroundColor Green
Write-Host "Output: $publish"
Write-Host 'Copy this entire WindowsAgent folder (including publish) to each target PC.'
