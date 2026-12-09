# M04 validation runner - starts the backend, runs probe + manual checks.
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$out = Join-Path $root 'target/validation/M04'
New-Item -ItemType Directory -Force -Path $out | Out-Null

$env:SPRING_PROFILES_ACTIVE = 'local'
$env:APP_CAPTCHA_DEV_MODE = 'true'
$env:APP_CAPTCHA_DEV_TOKEN = 'dev-captcha-ok'

$app = Start-Process -FilePath (Join-Path $root 'mvnw.cmd') `
    -ArgumentList 'spring-boot:run' `
    -WorkingDirectory $root `
    -RedirectStandardOutput (Join-Path $out 'app.log') `
    -RedirectStandardError (Join-Path $out 'app.err.log') `
    -PassThru -WindowStyle Hidden
$app.Id | Set-Content (Join-Path $out 'app.pid')

$ready = $false
for ($i = 0; $i -lt 90; $i++) {
    Start-Sleep -Seconds 2
    try {
        $h = Invoke-WebRequest -Uri 'http://localhost:8081/actuator/health' -UseBasicParsing -TimeoutSec 2
        if ($h.StatusCode -eq 200) { $ready = $true; break }
    } catch { }
}
if (-not $ready) { throw 'Backend nao subiu em http://localhost:8081/actuator/health' }

$props = @{}
Get-Content (Join-Path $root 'src/main/resources/application-local.properties') | ForEach-Object {
    if ($_ -match '^\s*([^#][^=]*)=(.*)$') { $props[$matches[1].Trim()] = $matches[2].Trim() }
}

$probeArgs = @(
    'scripts/security-probe/probe.py',
    '--base', 'http://localhost:8080',
    '--actuator-base', 'http://localhost:8081',
    '--log-file', 'logs/proinsight.log',
    '--admin-email', $props['default-user.email'],
    '--admin-password', $props['default-user.password'],
    '--jwt-secret', $props['jwt.secret'],
    '--captcha-token', 'dev-captcha-ok'
)

$ids = @('B1','B2','B3','B4','B5','B6','B7','B8','B9','B10','B11','B12','B13','B14','B15','E2','E3','E4','E5','E6')
$mainProbe = $probeArgs + @('--json', 'target/validation/M04/probe.json')
foreach ($id in $ids) { $mainProbe += @('--id', $id) }
& python @mainProbe
if ($LASTEXITCODE -ne 0) { throw "Probe M04 falhou com exit $LASTEXITCODE" }

$t305 = $probeArgs + @('--id', 'T3-05', '--json', 'target/validation/M04/probe-t305.json')
& python @t305
if ($LASTEXITCODE -ne 0) { throw "Probe T3-05 falhou com exit $LASTEXITCODE" }

# Manual checks run against the same instance and reset manual-notes.md.
& pwsh -NoProfile -ExecutionPolicy Bypass -File (Join-Path $root 'scripts/run-m04-manual.ps1')
if ($LASTEXITCODE -ne 0) { throw "Validacao manual falhou com exit $LASTEXITCODE" }

$notes = Join-Path $out 'manual-notes.md'
Add-Content -LiteralPath $notes -Value "`n## Probes`n" -Encoding UTF8
foreach ($file in @('probe.json', 'probe-t305.json')) {
    $path = Join-Path $out $file
    if (Test-Path $path) {
        $items = Get-Content $path -Raw | ConvertFrom-Json
        $pass = @($items | Where-Object status -eq 'PASS').Count
        $fail = @($items | Where-Object status -ne 'PASS').Count
        Add-Content -LiteralPath $notes -Value "- $file : PASS=$pass FAIL=$fail" -Encoding UTF8
    }
}
Add-Content -LiteralPath $notes -Value "`nFim: $(Get-Date -Format o)" -Encoding UTF8
