@echo off
setlocal
set "POWERSHELL_TELEMETRY_OPTOUT=1"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0Flash-ESP32.ps1" -Layout STORAGE
set "result=%ERRORLEVEL%"
pause
exit /b %result%
