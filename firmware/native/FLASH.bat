@echo off
setlocal
cd /d "%~dp0"
if not "%~2"=="--confirm" (
  echo Usage: FLASH.bat COM3 --confirm
  echo This replaces the existing flash layout after a verified full backup.
  exit /b 1
)
if "%~1"=="" exit /b 1
if not defined NPP_COMPILER exit /b 1
if not defined NPP_SDK_ROOT exit /b 1
python "%NPP_SDK_ROOT%\native\embedded.py" --compiler "%NPP_COMPILER%" flash --project "." --port "%~1" --confirm
exit /b %errorlevel%
