$ErrorActionPreference = 'Continue'
$serviceName = 'RubikaPcAgent'
$displayName = 'Rubika PC Shutdown Agent'
Stop-Service -Name $serviceName -Force -ErrorAction SilentlyContinue
& sc.exe delete $serviceName | Out-Null
Get-NetFirewallRule -DisplayName $displayName -ErrorAction SilentlyContinue | Remove-NetFirewallRule
& netsh.exe http delete urlacl url='http://+:8765/' | Out-Null
Write-Host 'Rubika PC Agent service, firewall rule and HTTP URL reservation removed.' -ForegroundColor Green
Write-Host 'For security, remove C:\ProgramData\RubikaPcAgent manually if you also want to delete its shared key.'
