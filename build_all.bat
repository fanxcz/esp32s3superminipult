@echo off
setlocal
set "POWERSHELL_TELEMETRY_OPTOUT=1"
set "MODE=%~1"
if not defined MODE set "MODE=auto"
if "%~2"=="" (
    powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0build.ps1" -Mode "%MODE%"
) else (
    powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0build.ps1" -Mode "%MODE%" -UploadPort "%~2"
)
set "RESULT=%ERRORLEVEL%"
if /i "%MODE%"=="auto" pause
exit /b %RESULT%
