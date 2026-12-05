# Central Service Registry for TraxEco Modular Backend (Ports 8200 - 8209)

$Script:TraxEcoRoot = Split-Path -Parent $PSScriptRoot
$Script:MavenCmd    = Join-Path $Script:TraxEcoRoot "apache-maven-3.9.6\bin\mvn.cmd"
$Script:DistDir     = Join-Path $Script:TraxEcoRoot "dist-services"
$Script:LogsDir     = Join-Path $Script:TraxEcoRoot "logs"

# Auto-detect JDK 21 so Maven + Lombok 1.18.34 and Spring Boot 3.2 always use JDK 21 even if JDK 24 is in system PATH
if (Test-Path "C:\Program Files\Java\jdk-21\bin\java.exe") {
    $env:JAVA_HOME = "C:\Program Files\Java\jdk-21"
    $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
    $Script:JavaExe = "C:\Program Files\Java\jdk-21\bin\java.exe"
} elseif (Test-Path "$env:USERPROFILE\.jdks\openjdk-21.0.1\bin\java.exe") {
    $env:JAVA_HOME = "$env:USERPROFILE\.jdks\openjdk-21.0.1"
    $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
    $Script:JavaExe = "$env:USERPROFILE\.jdks\openjdk-21.0.1\bin\java.exe"
} else {
    $Script:JavaExe = "java"
}

$Script:TraxEcoServices = @(
    [PSCustomObject]@{
        Key         = "gateway"
        Aliases     = @("gateway", "core", "auth", "admin", "traxeco-core-gateway", "8200")
        Module      = "traxeco-core-gateway"
        ServiceName = "TraxEco-Gateway"
        DisplayName = "TraxEco 00 - Core API Gateway & Auth (Port 8200)"
        Port        = 8200
        JarName     = "traxeco-core-gateway.jar"
        Xmx         = "512m"
        Routes      = "/api/auth, /api/accounts, /api/permissions, /api/apps, /ws-qc + Reverse Proxy"
    },
    [PSCustomObject]@{
        Key         = "fgs"
        Aliases     = @("fgs", "fgs-wh", "traxeco-fgs-wh", "8201")
        Module      = "traxeco-fgs-wh"
        ServiceName = "TraxEco-FGS"
        DisplayName = "TraxEco 01 - FGS Smart Warehouse & TotalTV (Port 8201)"
        Port        = 8201
        JarName     = "traxeco-fgs-wh.jar"
        Xmx         = "768m"
        Routes      = "/api/shipping, /api/location, /api/pack, /api/packing-plan, /api/pending-po, /api/plan-load, /api/inspection, /api/scan-history, /api/v2/label-config, /api/total-tv"
    },
    [PSCustomObject]@{
        Key         = "fabric"
        Aliases     = @("fabric", "fabric-wh", "fb", "traxeco-fabric-wh", "8202")
        Module      = "traxeco-fabric-wh"
        ServiceName = "TraxEco-FabricWH"
        DisplayName = "TraxEco 02 - Fabric Warehouse (Port 8202)"
        Port        = 8202
        JarName     = "traxeco-fabric-wh.jar"
        Xmx         = "768m"
        Routes      = "/api/fabric-wh/**"
    },
    [PSCustomObject]@{
        Key         = "qcfb"
        Aliases     = @("qcfb", "qcfb-wh", "qc", "traxeco-qcfb-wh", "8203")
        Module      = "traxeco-qcfb-wh"
        ServiceName = "TraxEco-QCFB"
        DisplayName = "TraxEco 03 - QCFB 4-Point Inspection & Scoring (Port 8203)"
        Port        = 8203
        JarName     = "traxeco-qcfb-wh.jar"
        Xmx         = "512m"
        Routes      = "/api/qcfb/**, /api/qc/**"
    },
    [PSCustomObject]@{
        Key         = "clinic"
        Aliases     = @("clinic", "traxeco-clinic", "8204")
        Module      = "traxeco-clinic"
        ServiceName = "TraxEco-Clinic"
        DisplayName = "TraxEco 04 - Clinic Management (Port 8204)"
        Port        = 8204
        JarName     = "traxeco-clinic.jar"
        Xmx         = "512m"
        Routes      = "/api/clinic/**"
    },
    [PSCustomObject]@{
        Key         = "f2s"
        Aliases     = @("f2s", "f2s-delivery", "traxeco-f2s-delivery", "8205")
        Module      = "traxeco-f2s-delivery"
        ServiceName = "TraxEco-F2S"
        DisplayName = "TraxEco 05 - F2S Delivery (Port 8205)"
        Port        = 8205
        JarName     = "traxeco-f2s-delivery.jar"
        Xmx         = "512m"
        Routes      = "/api/f2s/**, /api/f2s-delivery/**"
    },
    [PSCustomObject]@{
        Key         = "tcc"
        Aliases     = @("tcc", "tcc-template", "traxeco-tcc", "8206")
        Module      = "traxeco-tcc"
        ServiceName = "TraxEco-TCC"
        DisplayName = "TraxEco 06 - TCC Template (Port 8206)"
        Port        = 8206
        JarName     = "traxeco-tcc.jar"
        Xmx         = "512m"
        Routes      = "/api/tcc/**"
    },
    [PSCustomObject]@{
        Key         = "it"
        Aliases     = @("it", "it-inventory", "insw", "traxeco-it-inventory", "8207")
        Module      = "traxeco-it-inventory"
        ServiceName = "TraxEco-ITInventory"
        DisplayName = "TraxEco 07 - IT Inventory INSW/CEISA/ERP (Port 8207)"
        Port        = 8207
        JarName     = "traxeco-it-inventory.jar"
        Xmx         = "512m"
        Routes      = "/api/insw/**, /api/files/**, /api/master-data/**, /api/logs/**, /api/dashboard/**"
    },
    [PSCustomObject]@{
        Key         = "rd"
        Aliases     = @("rd", "rd-material", "rdml", "traxeco-rd-material", "8208")
        Module      = "traxeco-rd-material"
        ServiceName = "TraxEco-RDMaterial"
        DisplayName = "TraxEco 08 - RD Material Library & AI (Port 8208)"
        Port        = 8208
        JarName     = "traxeco-rd-material.jar"
        Xmx         = "512m"
        Routes      = "/api/rd-items/**"
    },
    [PSCustomObject]@{
        Key         = "coo"
        Aliases     = @("coo", "qc-accessory", "accessory-wh", "accessory", "traxeco-coo-accessory", "8209")
        Module      = "traxeco-coo-accessory"
        ServiceName = "TraxEco-COOAccessory"
        DisplayName = "TraxEco 09 - COO, QC Accessory & Accessory WH (Port 8209)"
        Port        = 8209
        JarName     = "traxeco-coo-accessory.jar"
        Xmx         = "512m"
        Routes      = "/api/coo/**, /api/qc-accessory/**, /api/accessory-wh/**"
    },
    [PSCustomObject]@{
        Key         = "factory"
        Aliases     = @("factory", "factory-api", "fa", "techdoc", "traxeco-factory-api", "8210")
        Module      = "traxeco-factory-api"
        ServiceName = "TraxEco-FactoryAPI"
        DisplayName = "TraxEco 10 - adidas Factory API / Tech Docs (Port 8210)"
        Port        = 8210
        JarName     = "traxeco-factory-api.jar"
        Xmx         = "384m"
        Routes      = "/api/factory-api/**"
    },
    [PSCustomObject]@{
        Key         = "kardex"
        Aliases     = @("kardex", "powerpick", "traxeco-kardex", "8211")
        Module      = "traxeco-kardex"
        ServiceName = "TraxEco-Kardex"
        DisplayName = "TraxEco 11 - Kardex PowerPick Report API (Port 8211)"
        Port        = 8211
        JarName     = "traxeco-kardex.jar"
        Xmx         = "384m"
        Routes      = "/api/kardex/**"
    }
)

function Resolve-TraxEcoService([string]$Name) {
    $clean = $Name.Trim().ToLower()
    foreach ($svc in $Script:TraxEcoServices) {
        if ($svc.Aliases -contains $clean) {
            return $svc
        }
    }
    return $null
}

function Test-PortListening([int]$Port) {
    try {
        $tcp = New-Object System.Net.Sockets.TcpClient
        $async = $tcp.BeginConnect("127.0.0.1", $Port, $null, $null)
        $wait = $async.AsyncWaitHandle.WaitOne(250, $false)
        if ($wait -and $tcp.Connected) {
            $tcp.Close()
            return $true
        }
        $tcp.Close()
        return $false
    } catch {
        return $false
    }
}

function Get-PortProcessId([int]$Port) {
    $conn = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($conn) {
        return $conn.OwningProcess
    }
    return $null
}

function Stop-ServiceOrPortProcess($Svc) {
    $winSvc = Get-Service -Name $Svc.ServiceName -ErrorAction SilentlyContinue
    if ($winSvc -and $winSvc.Status -ne 'Stopped') {
        Write-Host "  -> Stopping Windows Service [$($Svc.ServiceName)]..." -ForegroundColor Yellow
        Stop-Service -Name $Svc.ServiceName -Force -ErrorAction SilentlyContinue
    }
    $pidListening = Get-PortProcessId -Port $Svc.Port
    if ($pidListening) {
        Write-Host "  -> Stopping process PID $pidListening on port $($Svc.Port)..." -ForegroundColor Yellow
        Stop-Process -Id $pidListening -Force -ErrorAction SilentlyContinue
    }
    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    while ((Test-PortListening -Port $Svc.Port) -and $sw.ElapsedMilliseconds -lt 5000) {
        Start-Sleep -Milliseconds 150
    }
}

function Start-ServiceOrLocalProcess($Svc) {
    if (-not (Test-Path $Script:DistDir)) {
        New-Item -ItemType Directory -Force -Path $Script:DistDir | Out-Null
    }
    if (-not (Test-Path $Script:LogsDir)) {
        New-Item -ItemType Directory -Force -Path $Script:LogsDir | Out-Null
    }

    $winSvc = Get-Service -Name $Svc.ServiceName -ErrorAction SilentlyContinue
    if ($winSvc) {
        Write-Host "  -> Starting Windows Service [$($Svc.ServiceName)] on port $($Svc.Port)..." -ForegroundColor Cyan
        Start-Service -Name $Svc.ServiceName
    } else {
        $jarPath = Join-Path $Script:DistDir $Svc.JarName
        if (-not (Test-Path $jarPath)) {
            throw "Executable JAR not found at $jarPath. Run .\scripts\build-all.ps1 first."
        }
        $outLog = Join-Path $Script:LogsDir "$($Svc.Module).out.log"
        $errLog = Join-Path $Script:LogsDir "$($Svc.Module).err.log"
        $javaArgs = @(
            "-Xms128m",
            "-Xmx$($Svc.Xmx)",
            "-Dfile.encoding=UTF-8",
            "-jar",
            "`"$jarPath`""
        )
        Write-Host "  -> Starting standalone JAR [$($Svc.JarName)] on port $($Svc.Port)..." -ForegroundColor Cyan
        Start-Process -FilePath $Script:JavaExe `
            -ArgumentList $javaArgs `
            -WorkingDirectory $Script:TraxEcoRoot `
            -WindowStyle Hidden `
            -RedirectStandardOutput $outLog `
            -RedirectStandardError $errLog | Out-Null
    }
}
