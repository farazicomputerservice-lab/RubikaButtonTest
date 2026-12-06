param(
    [string]$ComputerIp = '127.0.0.1'
)
$secureKey = Read-Host 'Enter the shared PC_COMMAND_KEY' -AsSecureString
$ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secureKey)
try { $key = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr) }
finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr) }

$headers = @{ 'X-PC-Command-Key' = $key }
Invoke-RestMethod -Uri "http://${ComputerIp}:8765/api/health" -Headers $headers -Method Get
