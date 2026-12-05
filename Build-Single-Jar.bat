@echo off
chcp 65001 >nul
title TraxEco - Build Rieng File .JAR Cho Server
cd /d "%~dp0"

:MENU
cls
echo ==============================================================================
echo   BUILD RIENG 1 FILE .JAR DE COPY / UPLOAD LEN SERVER (MAT ~3 GIAY)
echo ==============================================================================
echo   [0] gateway  - traxeco-core-gateway.jar   (Port 8200)
echo   [1] fgs      - traxeco-fgs-wh.jar         (Port 8201 - Kho Thanh Pham FGS)
echo   [2] fabric   - traxeco-fabric-wh.jar      (Port 8202 - Kho Vai)
echo   [3] qcfb     - traxeco-qcfb-wh.jar        (Port 8203 - Kiem Vai 4 Diem)
echo   [4] clinic   - traxeco-clinic.jar         (Port 8204 - Phong Y Te)
echo   [5] f2s      - traxeco-f2s-delivery.jar   (Port 8205 - F2S Delivery)
echo   [6] tcc      - traxeco-tcc.jar            (Port 8206 - TCC Template)
echo   [7] it       - traxeco-it-inventory.jar   (Port 8207 - IT Inventory)
echo   [8] rd       - traxeco-rd-material.jar    (Port 8208 - RD Material)
echo   [9] coo      - traxeco-coo-accessory.jar  (Port 8209 - COO / QC Phu Lieu)
echo   [M] monitor  - traxeco-service-manager.jar(Port 8099 - Web Monitor UI)
echo   [A] ALL      - Build toan bo 10 file .JAR
echo   [Q] Thoat
echo ==============================================================================
set /p CHOICE="Nhap so thu tu App ban vua sua code (0-9, M, A, Q): "

set "APP_KEY="
if /i "%CHOICE%"=="0" set "APP_KEY=gateway"
if /i "%CHOICE%"=="1" set "APP_KEY=fgs"
if /i "%CHOICE%"=="2" set "APP_KEY=fabric"
if /i "%CHOICE%"=="3" set "APP_KEY=qcfb"
if /i "%CHOICE%"=="4" set "APP_KEY=clinic"
if /i "%CHOICE%"=="5" set "APP_KEY=f2s"
if /i "%CHOICE%"=="6" set "APP_KEY=tcc"
if /i "%CHOICE%"=="7" set "APP_KEY=it"
if /i "%CHOICE%"=="8" set "APP_KEY=rd"
if /i "%CHOICE%"=="9" set "APP_KEY=coo"
if /i "%CHOICE%"=="Q" exit /b 0

if /i "%CHOICE%"=="M" (
    powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\build-monitor-jar.ps1"
    pause
    goto MENU
)

if /i "%CHOICE%"=="A" (
    powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\build-all.ps1"
    copy /y "%~dp0dist-services\*.jar" "%~dp0Server-Deploy-Package\dist-services\" >nul
    echo.
    echo Da cap nhat toan bo 10 file .jar vao thu muc: Server-Deploy-Package\dist-services\
    pause
    goto MENU
)

if "%APP_KEY%"=="" (
    echo Lua chon khong hop le!
    timeout /t 2 >nul
    goto MENU
)

echo.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\deploy-app.ps1" %APP_KEY% -BuildOnly
copy /y "%~dp0dist-services\*.jar" "%~dp0Server-Deploy-Package\dist-services\" >nul
echo.
echo ==============================================================================
echo  HOAN TAT! File .JAR moi da san sang tai:
echo    %~dp0Server-Deploy-Package\dist-services\
echo  Ban chi can mo trang Monitor cua Server (http://IP-Server:8099)
echo  va bam nut [Upload .jar] tren the [%APP_KEY%] (hoac copy de file .jar va bam Restart)!
echo ==============================================================================
pause
goto MENU
