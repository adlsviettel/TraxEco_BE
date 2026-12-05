$ErrorActionPreference = "Stop"
$rootDir = Split-Path -Parent $PSScriptRoot
$javac = "C:\Program Files\Java\jdk-21\bin\javac.exe"
$jarExe = "C:\Program Files\Java\jdk-21\bin\jar.exe"
if (-not (Test-Path $javac)) { $javac = "javac" }
if (-not (Test-Path $jarExe)) { $jarExe = "jar" }

Write-Host "[Monitor 8099] Dang dong goi monitor\index.html + ServiceManagerMain.java -> traxeco-service-manager.jar..." -ForegroundColor Cyan

$classesDir = Join-Path $rootDir "monitor\build-classes"
if (Test-Path $classesDir) { Remove-Item -Recurse -Force $classesDir }
New-Item -ItemType Directory -Force -Path $classesDir | Out-Null

& $javac -encoding UTF-8 -d $classesDir (Join-Path $rootDir "monitor\ServiceManagerMain.java")
Copy-Item -Force (Join-Path $rootDir "monitor\index.html") (Join-Path $classesDir "index.html")
Set-Content -Path (Join-Path $classesDir "MANIFEST.MF") -Value "Main-Class: ServiceManagerMain`r`n" -Encoding ASCII

$outJar1 = Join-Path $rootDir "traxeco-service-manager.jar"
$outJar2 = Join-Path $rootDir "Server-Deploy-Package\traxeco-service-manager.jar"
$outJarV2 = Join-Path $rootDir "Server-Deploy-Package\traxeco-monitor-v2.jar"
& $jarExe cfm $outJar1 (Join-Path $classesDir "MANIFEST.MF") -C $classesDir .
$pkgDir = Join-Path $rootDir "Server-Deploy-Package"
if (Test-Path $pkgDir) {
    Copy-Item -Force $outJar1 $outJar2
    Copy-Item -Force $outJar1 $outJarV2
    Copy-Item -Force (Join-Path $rootDir "monitor\index.html") (Join-Path $pkgDir "index.html")
    $pkgMonitorDir = Join-Path $pkgDir "monitor"
    New-Item -ItemType Directory -Force -Path $pkgMonitorDir | Out-Null
    Copy-Item -Force (Join-Path $rootDir "monitor\index.html") (Join-Path $pkgMonitorDir "index.html")
    if (Test-Path (Join-Path $rootDir "services-registry.json")) {
        Copy-Item -Force (Join-Path $rootDir "services-registry.json") (Join-Path $pkgDir "services-registry.json")
    }
    if (Test-Path (Join-Path $rootDir "telegram-config.json")) {
        Copy-Item -Force (Join-Path $rootDir "telegram-config.json") (Join-Path $pkgDir "telegram-config.json")
    }
    if (Test-Path (Join-Path $rootDir "TraxEcoServiceHost.exe")) {
        Copy-Item -Force (Join-Path $rootDir "TraxEcoServiceHost.exe") (Join-Path $pkgDir "TraxEcoServiceHost.exe")
    }
    $pkgDist = Join-Path $pkgDir "dist-services"
    New-Item -ItemType Directory -Force -Path $pkgDist | Out-Null
    Copy-Item -Force (Join-Path $rootDir "dist-services\*.jar") $pkgDist
}

Write-Host "[Monitor 8099] HOAN TAT! Da cap nhat traxeco-service-manager.jar va Server-Deploy-Package\index.html!" -ForegroundColor Green
