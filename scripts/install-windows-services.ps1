<#
.SYNOPSIS
    Installs all 10 TraxEco Modular Backend JARs as independent Windows Services using NSSM or WinSW.
    Requires Administrator privileges.
.DESCRIPTION
    When installed as Windows Services (TraxEco-Gateway, TraxEco-FGS, TraxEco-FabricWH, etc.),
    each sub-application can be restarted independently via:
      Restart-Service TraxEco-FGS
    or rebuilt + redeployed in 1 command via:
      .\scripts\deploy-app.ps1 fgs
#>
param(
    [string]$JavaExe = "java"
)

$ErrorActionPreference = "Stop"
. "$PSScriptRoot\service-registry.ps1"

$isAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $isAdmin) {
    Write-Host "WARNING: Installing Windows Services requires running PowerShell as Administrator!" -ForegroundColor Red
    Write-Host "For non-Admin local testing, use: .\scripts\start-all-local.ps1" -ForegroundColor Yellow
    exit 1
}

if (-not (Test-Path $Script:DistDir)) {
    New-Item -ItemType Directory -Force -Path $Script:DistDir | Out-Null
}
if (-not (Test-Path $Script:LogsDir)) {
    New-Item -ItemType Directory -Force -Path $Script:LogsDir | Out-Null
}

# Check for NSSM in PATH or scripts/tools
$nssm = Get-Command "nssm.exe" -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Source
if (-not $nssm -and (Test-Path "$PSScriptRoot\tools\nssm.exe")) {
    $nssm = "$PSScriptRoot\tools\nssm.exe"
}

if (-not $nssm) {
    Write-Host "NSSM (Non-Sucking Service Manager) not found in PATH or scripts\tools\nssm.exe." -ForegroundColor Yellow
    Write-Host "Generating WinSW XML descriptors in dist-services\ so you can drop winsw.exe or nssm.exe in place..." -ForegroundColor Cyan
    foreach ($svc in $Script:TraxEcoServices) {
        $xmlPath = Join-Path $Script:DistDir "$($svc.ServiceName).xml"
        $xmlContent = @"
<service>
  <id>$($svc.ServiceName)</id>
  <name>$($svc.DisplayName)</name>
  <description>TraxEco Modular Backend Service - $($svc.Module) on Port $($svc.Port) ($($svc.Routes))</description>
  <executable>$JavaExe</executable>
  <arguments>-Xms128m -Xmx$($svc.Xmx) -Dfile.encoding=UTF-8 -jar "$($Script:DistDir)\$($svc.JarName)"</arguments>
  <workingdirectory>$Script:TraxEcoRoot</workingdirectory>
  <logpath>$Script:LogsDir</logpath>
  <log mode="roll-by-size">
    <sizeThreshold>10240</sizeThreshold>
    <keepFiles>5</keepFiles>
  </log>
  <onfailure action="restart" delay="3 sec"/>
</service>
"@
        Set-Content -Path $xmlPath -Value $xmlContent -Encoding UTF8
        Write-Host "  Generated $xmlPath" -ForegroundColor Green
    }
    Write-Host "Done! Place nssm.exe in scripts\tools\nssm.exe and re-run this script to register all 10 Windows Services automatically." -ForegroundColor Cyan
    exit 0
}

foreach ($svc in $Script:TraxEcoServices) {
    $jarPath = Join-Path $Script:DistDir $svc.JarName
    $outLog  = Join-Path $Script:LogsDir "$($svc.Module).out.log"
    $errLog  = Join-Path $Script:LogsDir "$($svc.Module).err.log"

    Write-Host "Registering Windows Service [$($svc.ServiceName)] (Port $($svc.Port))..." -ForegroundColor Cyan
    & $nssm install $svc.ServiceName $JavaExe "-Xms128m -Xmx$($svc.Xmx) -Dfile.encoding=UTF-8 -jar `"$jarPath`""
    & $nssm set $svc.ServiceName AppDirectory $Script:TraxEcoRoot
    & $nssm set $svc.ServiceName DisplayName $svc.DisplayName
    & $nssm set $svc.ServiceName Description "TraxEco Modular Backend - $($svc.Routes)"
    & $nssm set $svc.ServiceName AppStdout $outLog
    & $nssm set $svc.ServiceName AppStderr $errLog
    & $nssm set $svc.ServiceName Start SERVICE_AUTO_START
    Start-Service -Name $svc.ServiceName
}

Write-Host "All 10 TraxEco Windows Services registered and started!" -ForegroundColor Green
& "$PSScriptRoot\status.ps1"
