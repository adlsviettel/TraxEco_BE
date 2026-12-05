<#
.SYNOPSIS
    Compiles all 11 Maven modules and copies all 10 executable Spring Boot JARs into dist-services\.
#>
$ErrorActionPreference = "Stop"
. "$PSScriptRoot\service-registry.ps1"

$sw = [System.Diagnostics.Stopwatch]::StartNew()
Write-Host "=================================================================" -ForegroundColor Cyan
Write-Host " Building All 11 TraxEco Modular Backend Modules..." -ForegroundColor Cyan
Write-Host "=================================================================" -ForegroundColor Cyan

Push-Location $Script:TraxEcoRoot
try {
    & $Script:MavenCmd clean install -DskipTests
    if ($LASTEXITCODE -ne 0) {
        throw "Maven clean install failed!"
    }
} finally {
    Pop-Location
}

if (-not (Test-Path $Script:DistDir)) {
    New-Item -ItemType Directory -Force -Path $Script:DistDir | Out-Null
}

foreach ($svc in $Script:TraxEcoServices) {
    $srcJar = Join-Path $Script:TraxEcoRoot "$($svc.Module)\target\$($svc.JarName)"
    $dstJar = Join-Path $Script:DistDir $svc.JarName
    Copy-Item -Path $srcJar -Destination $dstJar -Force
}

$sw.Stop()
Write-Host ""
Write-Host "=================================================================" -ForegroundColor Green
Write-Host (" All 10 Executable Service JARs Built in {0:N1}s -> {1}" -f $sw.Elapsed.TotalSeconds, $Script:DistDir) -ForegroundColor Green
Write-Host "=================================================================" -ForegroundColor Green
$Script:TraxEcoServices | ForEach-Object {
    $jarFile = Get-Item (Join-Path $Script:DistDir $_.JarName)
    $sizeMb = [Math]::Round($jarFile.Length / 1MB, 1)
    Write-Host ("  [{0}] {1,-26} | Port {2} | {3,5} MB | Service: {4}" -f $_.Key.PadRight(7), $_.JarName, $_.Port, $sizeMb, $_.ServiceName)
}
