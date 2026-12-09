# M04 - Manual validation (runs against an already running backend)
$ErrorActionPreference = 'Stop'
$Base = 'http://localhost:8080'
$notes = 'target/validation/M04/manual-notes.md'
New-Item -ItemType Directory -Force -Path 'target/validation/M04' | Out-Null

function Note($text) { Add-Content -LiteralPath $notes -Value $text -Encoding UTF8 }

function Api {
    param([string]$Method, [string]$Path, $Body, [hashtable]$Headers)
    $params = @{
        Uri = "$Base$Path"; Method = $Method; SkipHttpErrorCheck = $true
        UseBasicParsing = $true; TimeoutSec = 30
    }
    if ($Headers) { $params.Headers = $Headers }
    if ($null -ne $Body) {
        $params.ContentType = 'application/json'
        $params.Body = ($Body | ConvertTo-Json -Depth 10)
    }
    $r = Invoke-WebRequest @params
    $content = $r.Content
    if ($content -is [byte[]]) { $content = [Text.Encoding]::UTF8.GetString($content) }
    return [pscustomobject]@{ Status = [int]$r.StatusCode; Body = $content }
}

function ProblemMessage($body) {
    try {
        $j = $body | ConvertFrom-Json
        $m = $j.detail
        if (-not $m) { $m = $j.message }
        if (-not $m) { $m = $j.title }
        return [string]$m
    } catch { return '' }
}

function New-Cpf {
    $d = @(1..9 | ForEach-Object { Get-Random -Minimum 0 -Maximum 10 })
    $sum = 0; for ($i = 0; $i -lt 9; $i++) { $sum += $d[$i] * (10 - $i) }
    $r = $sum % 11; $dv1 = if ($r -lt 2) { 0 } else { 11 - $r }
    $d = $d + $dv1
    $sum = 0; for ($i = 0; $i -lt 10; $i++) { $sum += $d[$i] * (11 - $i) }
    $r = $sum % 11; $dv2 = if ($r -lt 2) { 0 } else { 11 - $r }
    $d = $d + $dv2
    return ($d -join '')
}

function Format-Cpf([string]$cpf) {
    return ($cpf -replace '^(\d{3})(\d{3})(\d{3})(\d{2})$', '$1.$2.$3-$4')
}

function New-Tag { return [guid]::NewGuid().ToString('N').Substring(0, 10) }

function Register-Body([string]$tag, [string]$cpf, [bool]$includeCpf = $true) {
    $body = [ordered]@{
        email = "m04_$tag@probe.test"
        password = 'Str0ng!Pass'
        userName = "u_$tag"
        tenantType = 'PERSONAL_AUTONOMO'
        tenantName = "Personal $tag"
    }
    if ($includeCpf) { $body.cpf = $cpf }
    return $body
}

$captcha = @{ 'X-Captcha-Token' = 'dev-captcha-ok' }

# ------------------------------------------------------------------ reset notes
Set-Content -LiteralPath $notes -Value "# M04 - Validacao manual`n`nData: $(Get-Date -Format o)`n" -Encoding UTF8

# ------------------------------------------------------------------ app health
$health = Invoke-WebRequest -Uri 'http://localhost:8081/actuator/health' -UseBasicParsing -TimeoutSec 10
Note "- Health (8081): $([int]$health.StatusCode)"

# ------------------------------------------------------------------ admin login
$props = @{}
Get-Content 'src/main/resources/application-local.properties' | ForEach-Object {
    if ($_ -match '^\s*([^#][^=]*)=(.*)$') { $props[$matches[1].Trim()] = $matches[2].Trim() }
}
$loginBody = @{ login = $props['default-user.email']; password = $props['default-user.password'] }
$login = Api -Method Post -Path '/api/v1/auth/login' -Body $loginBody -Headers $captcha
if ($login.Status -ne 200) { throw "Admin login falhou: $($login.Status) $($login.Body)" }
$admin = $login.Body | ConvertFrom-Json
$adminToken = $admin.token
$adminTenant = ($admin.academiaPermissoes.PSObject.Properties | Select-Object -First 1).Name
$adminHeaders = @{ Authorization = "Bearer $adminToken" }
if ($adminTenant) { $adminHeaders['X-Academia-Id'] = $adminTenant }
Note "- Admin login: 200 (tenant=$adminTenant)"

# ------------------------------------------------------------------ 1) CPF obrigatorio
Note "`n## 1. CPF obrigatorio no registro"
$tag = New-Tag
$r = Api -Method Post -Path '/api/v1/auth/register' -Body (Register-Body $tag (New-Cpf) $false) -Headers $captcha
Note "- B1 sem CPF -> $($r.Status) (esperado 400) $(if ($r.Status -eq 400) {'OK'} else {'FALHOU'})"

$tag = New-Tag
$r = Api -Method Post -Path '/api/v1/auth/register' -Body (Register-Body $tag '' $true) -Headers $captcha
Note "- B2 CPF vazio -> $($r.Status) (esperado 400) $(if ($r.Status -eq 400) {'OK'} else {'FALHOU'})"

$tag = New-Tag
$r = Api -Method Post -Path '/api/v1/auth/register' -Body (Register-Body $tag '11111111111') -Headers $captcha
Note "- B3 CPF repetido -> $($r.Status) (esperado 400) $(if ($r.Status -eq 400) {'OK'} else {'FALHOU'})"

$tag = New-Tag
$r = Api -Method Post -Path '/api/v1/auth/register' -Body (Register-Body $tag '12345678900') -Headers $captcha
Note "- B4 CPF DV invalido -> $($r.Status) (esperado 400) $(if ($r.Status -eq 400) {'OK'} else {'FALHOU'})"

# ------------------------------------------------------------------ 2) normalizacao + duplicidade global
Note "`n## 2. CPF formatado x sem mascara / duplicidade global"
$cpf2 = New-Cpf
$tag = New-Tag
$r1 = Api -Method Post -Path '/api/v1/auth/register' -Body (Register-Body $tag (Format-Cpf $cpf2)) -Headers $captcha
$tag = New-Tag
$r2 = Api -Method Post -Path '/api/v1/auth/register' -Body (Register-Body $tag $cpf2) -Headers $captcha
$ok2 = ($r1.Status -in 200, 201) -and ($r2.Status -eq 409)
Note "- B5 formatado=$($r1.Status), sem mascara=$($r2.Status) (esperado 201/409) $(if ($ok2) {'OK'} else {'FALHOU'})"
$rMe = $null
if ($r1.Status -in 200, 201) {
    $tok = ($r1.Body | ConvertFrom-Json).token
    $rMe = Api -Method Get -Path '/api/v1/auth/me' -Headers @{ Authorization = "Bearer $tok" }
    $cpfMe = ($rMe.Body | ConvertFrom-Json).cpf
    Note "- B15 /auth/me devolve CPF normalizado: '$cpfMe' (esperado '$cpf2') $(if ($cpfMe -eq $cpf2) {'OK'} else {'FALHOU'})"
}

# ------------------------------------------------------------------ 4) CNPJ invalido (onboarding, academia, self-update)
Note "`n## 4. CNPJ invalido rejeitado"
$invalidCnpj = '11111111111111'

$onb = @{
    name = 'Academia M04 Inv'
    documentNumber = $invalidCnpj
    razaoSocial = 'Academia M04 Inv LTDA'
    email = 'acad_m04_inv@probe.test'
    telefone = '11999999999'
    endereco = @{ rua = 'Rua A'; numero = '100'; cidade = 'Sao Paulo'; estado = 'SP'; cep = '01000-000' }
}
$r = Api -Method Post -Path '/api/v1/onboarding/academia' -Body $onb -Headers $adminHeaders
Note "- CNPJ invalido onboarding/academia -> $($r.Status) (esperado 400) $(if ($r.Status -eq 400) {'OK'} else {'FALHOU'}) msg='$(ProblemMessage $r.Body)'"

$acad = @{
    ownerId = 'placeholder'
    nomeFantasia = 'Academia M04 Inv'
    razaoSocial = 'Academia M04 Inv LTDA'
    cnpj = $invalidCnpj
    telefone = '11999999999'
    endereco = @{ rua = 'Rua A'; numero = '100'; cidade = 'Sao Paulo'; estado = 'SP'; cep = '01000-000' }
}
$r = Api -Method Post -Path '/api/v1/academias' -Body $acad -Headers $adminHeaders
Note "- CNPJ invalido POST /academias -> $($r.Status) (esperado 400, 403 aceitavel se sem permissao) $(if ($r.Status -in 400,403) {'OK/ACEITAVEL'} else {'FALHOU'}) msg='$(ProblemMessage $r.Body)'"

$self = @{
    nomeFantasia = 'Academia M04 Inv'
    razaoSocial = 'Academia M04 Inv LTDA'
    cnpj = $invalidCnpj
    telefone = '11999999999'
}
$r = Api -Method Put -Path '/api/v1/auth/me/academia' -Body $self -Headers $adminHeaders
Note "- CNPJ invalido PUT /auth/me/academia -> $($r.Status) (esperado 400, 403 aceitavel se sem permissao) $(if ($r.Status -in 400,403) {'OK/ACEITAVEL'} else {'FALHOU'}) msg='$(ProblemMessage $r.Body)'"

# ------------------------------------------------------------------ 5) anti-enumeracao
Note "`n## 5. Anti-enumeracao no registro"
$cpf5 = New-Cpf
$tag5 = New-Tag
$base5 = Register-Body $tag5 $cpf5
$r = Api -Method Post -Path '/api/v1/auth/register' -Body $base5 -Headers $captcha
if ($r.Status -in 200, 201) {
    $dupEmail = Register-Body (New-Tag) (New-Cpf)
    $dupEmail.email = $base5.email
    $dupUser = Register-Body (New-Tag) (New-Cpf)
    $dupUser.userName = $base5.userName
    $dupCpf = Register-Body (New-Tag) $cpf5
    $ra = Api -Method Post -Path '/api/v1/auth/register' -Body $dupEmail -Headers $captcha
    $rb = Api -Method Post -Path '/api/v1/auth/register' -Body $dupUser -Headers $captcha
    $rc = Api -Method Post -Path '/api/v1/auth/register' -Body $dupCpf -Headers $captcha
    $msgs = @((ProblemMessage $ra.Body), (ProblemMessage $rb.Body), (ProblemMessage $rc.Body))
    $sameStatus = ($ra.Status -eq $rb.Status) -and ($rb.Status -eq $rc.Status)
    $sameMsg = ($msgs[0] -eq $msgs[1]) -and ($msgs[1] -eq $msgs[2]) -and $msgs[0]
    Note "- B10 dup email/userName/CPF: status=[$($ra.Status),$($rb.Status),$($rc.Status)] msg unica=$sameMsg ($($msgs[0])) $(if ($sameStatus -and $sameMsg) {'OK'} else {'FALHOU'})"
} else {
    Note "- B10 precondicao registro base falhou: $($r.Status) $($r.Body)"
}

# ------------------------------------------------------------------ 3) CPF cliente por academia
Note "`n## 3. CPF cliente por academia vs CPF usuario global"
Note "- Coberto pelo probe T3-05 (executado separadamente): 201 mesma academia? -> ver probe-t305.json"

# ------------------------------------------------------------------ summary
$fails = Select-String -Path $notes -Pattern 'FALHOU' | Measure-Object
Note "`n## Resumo"
Note "- Checks com FALHOU: $($fails.Count)"
Note "- Data fim: $(Get-Date -Format o)"
Get-Content -LiteralPath $notes