@echo off
setlocal
set "PULT_SELF=%~f0"
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference='Stop'; $p=Get-Content -Raw -LiteralPath $env:PULT_SELF; $split=$p -split '(?m)^# === POWERSHELL ===\r?\n',2; & ([ScriptBlock]::Create($split[1]))"
set "RESULT=%ERRORLEVEL%"
pause
exit /b %RESULT%
# === POWERSHELL ===
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$tag = 'v6.0.0-dev.2'
$base = "https://github.com/fanxcz/pultesp32s3/releases/download/$tag"
$dir = Join-Path $env:LOCALAPPDATA "PultFlasher\$tag"
[void](New-Item -ItemType Directory -Force $dir)
$zip = 'pult-6-native-esp32s3-storage-dev.zip'
$exe = 'Pult-Flasher-windows.exe'
$sums = Join-Path $dir 'SHA256SUMS.txt'
Write-Host "Pult $tag : STORAGE / PSRAM RAM disk / clean installation"
try {
    Invoke-WebRequest -UseBasicParsing "$base/SHA256SUMS.txt" -OutFile $sums
} catch {
    throw "The verified development release is not available yet. Check https://github.com/fanxcz/pultesp32s3/releases. Nothing was erased."
}
function Get-VerifiedAsset([string]$name) {
    $escaped = [regex]::Escape($name)
    $lines = @(Get-Content -LiteralPath $sums | Where-Object { $_ -match "^[a-fA-F0-9]{64}\s+\*?$escaped$" })
    if ($lines.Count -ne 1) { throw "Missing or ambiguous checksum for $name" }
    $expected = $lines[0].Substring(0,64).ToLowerInvariant()
    $path = Join-Path $dir $name
    if (!(Test-Path -LiteralPath $path) -or (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant() -ne $expected) {
        Write-Host "Downloading $name"
        $part = "$path.partial"
        Invoke-WebRequest -UseBasicParsing "$base/$name" -OutFile $part
        if ((Get-FileHash -LiteralPath $part -Algorithm SHA256).Hash.ToLowerInvariant() -ne $expected) { throw "SHA256 mismatch for $name" }
        Move-Item -LiteralPath $part -Destination $path -Force
    }
    return @{Path=$path; SHA=$expected}
}
$firmware = Get-VerifiedAsset $zip
$flasher = Get-VerifiedAsset $exe
Write-Host 'Hold BOOT, tap RESET, release BOOT. Use a USB data cable.'
[void](Read-Host 'Press Enter when Windows detects ESP32')
& $flasher.Path list
if ($LASTEXITCODE -ne 0) { throw 'Unable to list ports' }
$port = (Read-Host 'COM port (Enter = auto detect a single native ESP32)').Trim()
$baud = (Read-Host 'Baud: ENTER = 921600; 460800 or 115200 for unstable USB').Trim()
if (!$baud) { $baud = '921600' }
if ($baud -notin @('921600','460800','115200')) { throw 'Invalid baud rate' }
$arguments = @('--baud',$baud)
if ($port) {
    if ($port -notmatch '^COM[1-9][0-9]*$') { throw 'Invalid COM port' }
    $arguments += @('--port',$port)
}
Write-Host 'This erases old firmware, settings and files AFTER two matching 4 MiB backup reads.'
$arguments += @('flash-native',$firmware.Path,'--sha256',$firmware.SHA,'--erase-all')
& $flasher.Path @arguments
if ($LASTEXITCODE -ne 0) { throw 'Flash failed. If the device is still in BOOT, retry with a lower baud rate.' }
Write-Host 'SUCCESS. Reconnect USB without BOOT. Use physical UART for setup credentials.' -ForegroundColor Green

