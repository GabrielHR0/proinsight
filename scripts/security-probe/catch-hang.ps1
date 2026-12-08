$ErrorActionPreference = 'SilentlyContinue'
# wait for app
for ($i=0; $i -lt 60; $i++) { if (Test-NetConnection localhost -Port 8080 -InformationLevel Quiet -WarningAction SilentlyContinue) { break }; Start-Sleep 2 }
$body = '{"email":"hang' + (Get-Random) + '@probe.test","password":"Str0ng!Pass","userName":"hang' + (Get-Random) + '","tenantType":"PERSONAL_AUTONOMO","tenantName":"P hang"}'
$job = Start-Job -ScriptBlock { param($b) Invoke-WebRequest -Uri http://localhost:8080/api/v1/auth/register -Method POST -ContentType 'application/json' -Body $b -SkipHttpErrorCheck -TimeoutSec 40 | Select-Object StatusCode } -ArgumentList $body
Start-Sleep 8
$p = (Get-CimInstance Win32_Process -Filter "Name='java.exe'" | Where-Object { $_.CommandLine -match 'proinsight' -and $_.CommandLine -notmatch 'plexus-classworlds' } | Select-Object -First 1).ProcessId
"pid=$p"
jstack $p > "$PSScriptRoot\threaddump.txt"
$lines = Get-Content "$PSScriptRoot\threaddump.txt"
$in = $false; $buf = @()
foreach ($l in $lines) {
  if ($l -match '^"http-nio-8080-exec') { if ($buf -match 'prosup') { $buf | Select-Object -First 45 ; '-----' }; $buf = @($l); $in = $true; continue }
  if ($in) { if ($l -eq '') { $in = $false } else { $buf += $l } }
}
if ($buf -match 'prosup') { $buf | Select-Object -First 45 }
Receive-Job $job -Wait
