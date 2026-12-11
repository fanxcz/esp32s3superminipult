# Сборка всего проекта: прошивка + APK (+ прошивка на плату)
@echo off
setlocal
set ROOT=%~dp0
set FQBN=esp32:esp32:esp32s3:USBMode=default,CDCOnBoot=cdc,UploadMode=cdc,PSRAM=opi,FlashSize=4M,PartitionScheme=min_spiffs
set ARDUINO_CLI=D:\esp\tools\arduino-cli\arduino-cli.exe
set BUILD=%ROOT%fw_build4m

echo === 1/3 Прошивка: компиляция ===
if not exist "%BUILD%" mkdir "%BUILD%"
"%ARDUINO_CLI%" compile --fqbn "%FQBN%" --build-path "%BUILD%" "%ROOT%firmware\esp32_hid\esp32_hid.ino"
if errorlevel 1 ( echo ОШИБКА компиляции прошивки & exit /b 1 )

echo === 2/3 APK ===
powershell -NoProfile -ExecutionPolicy Bypass -File "%ROOT%apk\build_apk.ps1"
if errorlevel 1 ( echo ОШИБКА сборки APK & exit /b 1 )

echo === 3/3 Прошивка на плату (если подключена) ===
"%ARDUINO_CLI%" upload -p COM4 --fqbn "%FQBN%" --input-dir "%BUILD%" "%ROOT%firmware\esp32_hid\esp32_hid.ino"
if errorlevel 1 (
  echo Плата не ответила на COM4 — пробую COM3...
  "%ARDUINO_CLI%" upload -p COM3 --fqbn "%FQBN%" --input-dir "%BUILD%" "%ROOT%firmware\esp32_hid\esp32_hid.ino"
)

echo.
echo Готово: APK -^> %ROOT%apk\pult-esp.apk
echo Плата перезагрузится — подключи телефон к ESP32-HID-AP
endlocal
