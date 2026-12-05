@echo off
REM Kiem tra ket noi toi adidas Factory API; neu OK thi tu dong restart rieng module Factory API (Port 8210)
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\test-factory-api.ps1" -Apply
echo.
pause
