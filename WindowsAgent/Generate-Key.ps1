$bytes = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
$key = [Convert]::ToBase64String($bytes)
Write-Host 'Shared key (copy it to Wemos PC_COMMAND_KEY and use the same key on all three PCs):' -ForegroundColor Yellow
Write-Host $key -ForegroundColor Green
