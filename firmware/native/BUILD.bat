@echo off
setlocal
cd /d "%~dp0"
if not defined NPP_COMPILER (
  echo Set NPP_COMPILER to the tested npp.exe
  exit /b 1
)
if not defined NPP_SDK_ROOT (
  echo Set NPP_SDK_ROOT to the pinned N++ checkout
  exit /b 1
)
if not defined IDF_PATH (
  echo Activate ESP-IDF 5.5.2 first
  exit /b 1
)
idf.py set-target esp32s3 || exit /b 1
idf.py build || exit /b 1
python native_tool.py package || exit /b 1
