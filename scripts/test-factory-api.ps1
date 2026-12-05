<#
.SYNOPSIS
    Kiem tra nhanh ket noi toi adidas Factory API tu file config\factory-api.properties.
    Tuy chon -Apply: neu ket noi thanh cong, tu dong restart module traxeco-factory-api (port 8210).
.EXAMPLE
    .\scripts\test-factory-api.ps1
    .\scripts\test-factory-api.ps1 -Apply
    .\scripts\test-factory-api.ps1 -PoNumber 0901346660
    .\scripts\test-factory-api.ps1 -ConfigPath .\config\factory-api.properties
#>
param(
    [string]$ConfigPath,
    [string]$PoNumber,
    [switch]$Apply
)

$ErrorActionPreference = "Stop"
# Bat buoc bat TLS 1.2/1.3 tren Windows PowerShell 5.1 khi goi HTTPS (Azure AD / adidas)
try { [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12 -bor [Net.SecurityProtocolType]::Tls13 }
catch { [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12 }
. "$PSScriptRoot\service-registry.ps1"

if (-not $ConfigPath) {
    $ConfigPath = Join-Path $Script:TraxEcoRoot "config\factory-api.properties"
}

function Read-PropertiesFile([string]$Path) {
    $map = @{}
    if (-not (Test-Path $Path)) { return $map }
    foreach ($raw in (Get-Content -Path $Path -Encoding UTF8)) {
        $line = $raw.Trim()
        if (-not $line -or $line.StartsWith("#") -or $line.StartsWith("!")) { continue }
        $idx = $line.IndexOf("=")
        if ($idx -lt 1) { continue }
        $k = $line.Substring(0, $idx).Trim()
        $v = $line.Substring($idx + 1).Trim()
        $map[$k] = $v
    }
    return $map
}

function Get-Prop($Map, [string]$Key, [string]$Default = "") {
    if ($Map.ContainsKey($Key) -and $Map[$Key] -ne "") { return $Map[$Key] }
    return $Default
}

function Read-HttpErrorBody($Err) {
    try {
        if ($Err.ErrorDetails -and $Err.ErrorDetails.Message) { return $Err.ErrorDetails.Message }
        $resp = $Err.Exception.Response
        if ($resp) {
            $stream = $resp.GetResponseStream()
            if ($stream) {
                $reader = New-Object System.IO.StreamReader($stream)
                return $reader.ReadToEnd()
            }
        }
    } catch {}
    return $Err.Exception.Message
}

function Get-HttpStatusCode($Err) {
    try { return [int]$Err.Exception.Response.StatusCode } catch { return 0 }
}

function Get-HttpResponseHeader($Err, [string]$HeaderName) {
    try {
        $resp = $Err.Exception.Response
        if ($resp -and $resp.Headers) {
            return $resp.Headers[$HeaderName]
        }
    } catch {}
    return ""
}

function Decode-JwtPayload([string]$Jwt) {
    try {
        $parts = $Jwt.Split(".")
        if ($parts.Length -lt 2) { return $null }
        $b64 = $parts[1].Replace("-", "+").Replace("_", "/")
        switch ($b64.Length % 4) {
            2 { $b64 += "==" }
            3 { $b64 += "=" }
        }
        $json = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($b64))
        return ($json | ConvertFrom-Json)
    } catch {
        return $null
    }
}

Write-Host "=================================================================" -ForegroundColor Cyan
Write-Host "  KIEM TRA KET NOI ADIDAS FACTORY API (Tech Doc API)" -ForegroundColor Cyan
Write-Host "=================================================================" -ForegroundColor Cyan
Write-Host "  File cau hinh: $ConfigPath" -ForegroundColor Gray

$cfg = Read-PropertiesFile -Path $ConfigPath
$baseUrl      = (Get-Prop $cfg "factory-api.base-url" "http://localhost:4010").TrimEnd("/")
$authType     = (Get-Prop $cfg "factory-api.auth.type" "NONE").ToUpper()
$acceptVer    = Get-Prop $cfg "factory-api.accept-version" "V1"
$arrayStyle   = (Get-Prop $cfg "factory-api.array-param-style" "REPEAT").ToUpper()
$tokenUrl     = Get-Prop $cfg "factory-api.auth.token-url"
$clientId     = Get-Prop $cfg "factory-api.auth.client-id"
$clientSecret = Get-Prop $cfg "factory-api.auth.client-secret"
$scope        = Get-Prop $cfg "factory-api.auth.scope"
if ($scope -and $clientId) {
    $scope = $scope.Replace('${factory-api.auth.client-id}', $clientId)
}
$resource     = Get-Prop $cfg "factory-api.auth.resource"
$audience     = Get-Prop $cfg "factory-api.auth.audience"
$clientMethod = (Get-Prop $cfg "factory-api.auth.client-auth-method" "BODY").ToUpper()
$apiKeyHeader = Get-Prop $cfg "factory-api.auth.api-key-header" "x-api-key"
$apiKey       = Get-Prop $cfg "factory-api.auth.api-key"
$bearerToken  = Get-Prop $cfg "factory-api.auth.bearer-token"
$username     = Get-Prop $cfg "factory-api.auth.username"
$password     = Get-Prop $cfg "factory-api.auth.password"

$mode = if ($baseUrl -match "://(localhost|127\.0\.0\.1)") { "MOCK (local)" } else { "LIVE (adidas)" }
Write-Host "  Che do       : $mode" -ForegroundColor $(if ($mode -like "MOCK*") { "Yellow" } else { "Green" })
Write-Host "  Base URL     : $baseUrl"
Write-Host "  Auth Type    : $authType"
Write-Host ""

# Kiem tra gia tri placeholder chua thay
foreach ($kv in @(
    @("base-url", $baseUrl), @("token-url", $tokenUrl), @("scope", $scope),
    @("client-id", $clientId), @("client-secret", $clientSecret)
)) {
    if ($kv[1] -match "<.+>") {
        Write-Host "[LOI] Gia tri '$($kv[0])' van con placeholder: $($kv[1])" -ForegroundColor Red
        Write-Host "      Hay mo file config\factory-api.properties va dien gia tri that!" -ForegroundColor Yellow
        exit 1
    }
}

$headers = @{ "Accept" = "application/hal+json" }
if ($acceptVer) { $headers["Accept-Version"] = $acceptVer }

# Extra headers (ho tro ca factory-api.extra-headers.[Ocp-Apim-Subscription-Key] va khong ngoac)
foreach ($k in $cfg.Keys) {
    if ($k.StartsWith("factory-api.extra-headers.") -and $cfg[$k]) {
        $hName = $k.Substring("factory-api.extra-headers.".Length).Trim("[", "]")
        $headers[$hName] = $cfg[$k]
        Write-Host "  Extra Header : $hName = (da dien)" -ForegroundColor Gray
    }
}

# ---- BUOC 1: Xac thuc / Lay OAuth2 Token ----
if ($authType -eq "OAUTH2_CLIENT_CREDENTIALS") {
    Write-Host "[1/2] Dang lay OAuth2 access_token tu $tokenUrl ..." -ForegroundColor Cyan
    if (-not $tokenUrl -or -not $clientId -or -not $clientSecret) {
        Write-Host "  [FAIL] Thieu token-url, client-id hoac client-secret trong config\factory-api.properties" -ForegroundColor Red
        exit 1
    }
    $form = @{ "grant_type" = "client_credentials" }
    $tokHeaders = @{ "Accept" = "application/json" }
    if ($clientMethod -eq "BASIC") {
        $b64 = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes("$clientId`:$clientSecret"))
        $tokHeaders["Authorization"] = "Basic $b64"
    } else {
        $form["client_id"] = $clientId
        $form["client_secret"] = $clientSecret
    }
    if ($scope)    { $form["scope"] = $scope }
    if ($resource) { $form["resource"] = $resource }
    if ($audience) { $form["audience"] = $audience }

    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    try {
        $tokRes = Invoke-RestMethod -Method Post -Uri $tokenUrl -Headers $tokHeaders -Body $form -ContentType "application/x-www-form-urlencoded" -TimeoutSec 20
        $sw.Stop()
        if (-not $tokRes.access_token) {
            Write-Host "  [FAIL] Token endpoint khong tra ve access_token!" -ForegroundColor Red
            exit 1
        }
        $headers["Authorization"] = "Bearer $($tokRes.access_token)"
        if ($apiKey -and $apiKeyHeader) { $headers[$apiKeyHeader] = $apiKey }
        Write-Host ("  [OK] Lay token thanh cong! (expires_in={0}s, {1}ms)" -f $tokRes.expires_in, $sw.ElapsedMilliseconds) -ForegroundColor Green
        $jwt = Decode-JwtPayload $tokRes.access_token
        if ($jwt) {
            $rolesStr = if ($jwt.roles) { ($jwt.roles -join ", ") } else { "(khong co)" }
            $scpStr = if ($jwt.scp) { $jwt.scp } else { "(khong co)" }
            Write-Host ("       JWT aud={0} | roles=[{1}] | scp={2}" -f $jwt.aud, $rolesStr, $scpStr) -ForegroundColor Gray
        }
    } catch {
        $sw.Stop()
        $st = Get-HttpStatusCode $_
        $body = Read-HttpErrorBody $_
        Write-Host "  [FAIL] Loi lay OAuth2 token (HTTP $st):" -ForegroundColor Red
        Write-Host "         $body" -ForegroundColor Yellow
        exit 1
    }
} elseif ($authType -eq "API_KEY") {
    $headers[$apiKeyHeader] = $apiKey
    Write-Host "[1/2] Xac thuc: API_KEY ($apiKeyHeader)" -ForegroundColor Cyan
} elseif ($authType -eq "BEARER") {
    $headers["Authorization"] = "Bearer $bearerToken"
    Write-Host "[1/2] Xac thuc: BEARER token" -ForegroundColor Cyan
} elseif ($authType -eq "BASIC") {
    $b64 = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes("$username`:$password"))
    $headers["Authorization"] = "Basic $b64"
    Write-Host "[1/2] Xac thuc: BASIC" -ForegroundColor Cyan
} else {
    Write-Host "[1/2] Xac thuc: NONE (che do mock/khong xac thuc)" -ForegroundColor Cyan
}

# ---- BUOC 2: Goi thu GET /tech-specs?limit=1 (neu tra 400 do thieu bo loc, tu dong thu lai voi 48h) ----
$apiUri = "$baseUrl/tech-specs?limit=1&offset=0"
Write-Host "[2/2] Dang goi thu GET $apiUri ..." -ForegroundColor Cyan
$sw2 = [System.Diagnostics.Stopwatch]::StartNew()
$res = $null
try {
    try {
        $res = Invoke-RestMethod -Method Get -Uri $apiUri -Headers $headers -TimeoutSec 30
    } catch {
        if ((Get-HttpStatusCode $_) -eq 400) {
            $nowUtc = (Get-Date).ToUniversalTime()
            $sIso = $nowUtc.AddHours(-48).ToString("yyyy-MM-ddTHH:mm:ssZ")
            $eIso = $nowUtc.ToString("yyyy-MM-ddTHH:mm:ssZ")
            $apiUri2 = "$baseUrl/tech-specs?createdAtStart=$sIso&createdAtEnd=$eIso&limit=1&offset=0"
            Write-Host "      (API tra 400 khi khong co filter -> thu lai voi khoang 48h: $apiUri2)" -ForegroundColor Yellow
            $res = Invoke-RestMethod -Method Get -Uri $apiUri2 -Headers $headers -TimeoutSec 30
        } else {
            throw
        }
    }
    $sw2.Stop()
    $total = $res.totalCount
    Write-Host ("  [OK] API 200 OK! totalCount={0} ({1}ms)" -f $total, $sw2.ElapsedMilliseconds) -ForegroundColor Green

    $first = $null
    if ($res._embedded -and $res._embedded.techSpecs -and $res._embedded.techSpecs.Count -gt 0) {
        $first = $res._embedded.techSpecs[0]
    }
    if ($first) {
        Write-Host ("       PO mau: {0} | Recipe: {1} | Article: {2} | Factory: {3}" -f $first.poNumber, $first.recipeId, $first.articleNumber, $first.factoryCode) -ForegroundColor White
    } else {
        Write-Host "       (Chua co PO nao hoac can them bo loc createdAtStart/poNumber)" -ForegroundColor Yellow
    }
} catch {
    $sw2.Stop()
    $st = Get-HttpStatusCode $_
    $body = Read-HttpErrorBody $_
    $wwwAuth = Get-HttpResponseHeader $_ "WWW-Authenticate"
    Write-Host "  [FAIL] Loi goi /tech-specs (HTTP $st):" -ForegroundColor Red
    if ($wwwAuth) {
        Write-Host "         WWW-Authenticate: $wwwAuth" -ForegroundColor Yellow
    }
    if ($st -eq 403) {
        Write-Host "         -> Token da OK nhung adidas tra 403 Forbidden: quyen API cua Trax (Q5S002) co the chua duoc duyet hoac sai scope!" -ForegroundColor Yellow
    } elseif ($st -eq 401) {
        Write-Host "         -> API tu choi token (401): kiem tra lai scope / audience / extra-headers!" -ForegroundColor Yellow
    } elseif ($st -eq 404) {
        Write-Host "         -> Khong tim thay endpoint (404): kiem tra lai base-url (nho phai co /factory)!" -ForegroundColor Yellow
    }
    Write-Host "         Chi tiet: $body" -ForegroundColor Gray

    if ($st -eq 403 -and $baseUrl -match "^https://([a-z0-9-]+)-gts\.api\.3stripes\.io/factory$") {
        $curEnv = $Matches[1]
        Write-Host ""
        Write-Host "  [Kiem tra them] Dang thu cac moi truong GTS khac voi cung token nay..." -ForegroundColor Cyan
        foreach ($envName in @("eu", "preprod-eu", "qa-eu", "dev")) {
            if ($envName -eq $curEnv) { continue }
            $altUrl = "https://$envName-gts.api.3stripes.io/factory/tech-specs?limit=1&offset=0"
            try {
                $altRes = Invoke-RestMethod -Method Get -Uri $altUrl -Headers $headers -TimeoutSec 15
                Write-Host ("    [OK] {0,-10} -> HTTP 200 OK! totalCount={1}" -f $envName, $altRes.totalCount) -ForegroundColor Green
            } catch {
                $altSt = Get-HttpStatusCode $_
                $altWww = Get-HttpResponseHeader $_ "WWW-Authenticate"
                Write-Host ("    [X]  {0,-10} -> HTTP {1} ({2})" -f $envName, $altSt, $altWww) -ForegroundColor Gray
            }
        }
    }
    exit 1
}

# ---- TUY CHON: Kiem tra PO cu the + kieu truyen mang (REPEAT vs BRACKETS) ----
if ($PoNumber) {
    Write-Host ""
    Write-Host "[Bonus] Kiem tra loc theo PO '$PoNumber' voi 2 kieu query (REPEAT vs BRACKETS)..." -ForegroundColor Cyan
    foreach ($pair in @(@("REPEAT", "poNumber=$PoNumber"), @("BRACKETS", "poNumber[]=$PoNumber"))) {
        $u = "$baseUrl/tech-specs?$($pair[1])&limit=5"
        try {
            $r = Invoke-RestMethod -Method Get -Uri $u -Headers $headers -TimeoutSec 20
            Write-Host ("  [OK] {0,-8} ({1}) -> totalCount={2}" -f $pair[0], $pair[1], $r.totalCount) -ForegroundColor Green
        } catch {
            Write-Host ("  [X]  {0,-8} ({1}) -> HTTP {2}" -f $pair[0], $pair[1], (Get-HttpStatusCode $_)) -ForegroundColor Yellow
        }
    }
}

Write-Host ""
Write-Host "=================================================================" -ForegroundColor Green
Write-Host "  KET NOI THANH CONG!" -ForegroundColor Green
Write-Host "=================================================================" -ForegroundColor Green

if ($Apply) {
    Write-Host ""
    Write-Host "[Apply] Dang restart rieng module traxeco-factory-api (Port 8210)..." -ForegroundColor Cyan
    $svc = Resolve-TraxEcoService -Name "factory"
    if (-not $svc) { throw "Khong tim thay service 'factory' trong service-registry.ps1" }
    $jarPath = Join-Path $Script:DistDir $svc.JarName
    if (-not (Test-Path $jarPath)) {
        Write-Host "  Chua co JAR trong dist-services -> goi deploy-app.ps1 factory..." -ForegroundColor Yellow
        & "$PSScriptRoot\deploy-app.ps1" factory
        exit $LASTEXITCODE
    }
    Stop-ServiceOrPortProcess -Svc $svc
    Start-ServiceOrLocalProcess -Svc $svc
    $sw3 = [System.Diagnostics.Stopwatch]::StartNew()
    Write-Host "  -> Doi Port $($svc.Port) len..." -NoNewline
    while (-not (Test-PortListening -Port $svc.Port) -and $sw3.Elapsed.TotalSeconds -lt 35) {
        Start-Sleep -Milliseconds 300
        Write-Host "." -NoNewline
    }
    Write-Host ""
    if (Test-PortListening -Port $svc.Port) {
        Write-Host "  [OK] traxeco-factory-api da khoi dong lai tren Port $($svc.Port) voi cau hinh MOI!" -ForegroundColor Green
        Write-Host "       Mo TraxEco -> adidas Tech Docs -> Dong bo du lieu -> bam 'Dong bo ngay'!" -ForegroundColor Cyan
    } else {
        Write-Host "  [FAIL] Port $($svc.Port) khong len trong 35s. Xem logs\traxeco-factory-api.err.log" -ForegroundColor Red
        exit 1
    }
} else {
    Write-Host "  Buoc tiep theo: Double-click  Apply-Factory-API-Config.bat  de ap dung ngay vao TraxEco!" -ForegroundColor Cyan
}
