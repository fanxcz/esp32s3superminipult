$ErrorActionPreference = 'Stop'
Set-StrictMode -Version 2
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$root = $PSScriptRoot
$tools = Join-Path $env:LOCALAPPDATA 'EspPult\Tools'
$dist = Join-Path $root 'dist'

function Invoke-Tool {
    param([string]$Bin, [string[]]$Arguments)
    & $Bin @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$(Split-Path -Leaf $Bin) failed with exit code $LASTEXITCODE." }
}

function Get-Archive {
    param([string]$Url, [string]$Output)
    $cache = Join-Path $tools ('download-' + [Guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Force $cache | Out-Null
    try {
        $zip = Join-Path $cache 'download.zip'
        Write-Host "Downloading $Url"
        Invoke-WebRequest -UseBasicParsing -Uri $Url -OutFile $zip
        Expand-Archive -LiteralPath $zip -DestinationPath $Output -Force
    } finally {
        Remove-Item -LiteralPath $cache -Recurse -Force
    }
}


try {
    $data = Join-Path $root 'data'
    $app = Join-Path $data 'app.bin'
    $selector = Join-Path $data 'boot_app0.bin'
    if ((Get-Item $app).Length -gt 0x190000 -or (Get-FileHash $app).Hash -ne 'f277bf8cb05822accae93b231bc3bdfa5968545d4f6ff5a9d8aefe823651194d') {throw 'Invalid application image'}
    if ((Get-Item $selector).Length -ne 8192 -or (Get-FileHash $selector).Hash -ne 'f94c5d786a7a8fab06ac5d10e33bf37711a6697636dc037559ea19cc410a17f0') {throw 'Invalid boot selector'}
    New-Item -ItemType Directory -Force $tools | Out-Null
    $flashTool = Join-Path $tools 'esptool-5.3.1'
    $cli = Get-ChildItem -LiteralPath $flashTool -Recurse -Filter 'esptool.exe' -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if (-not $cli) {
        Get-Archive 'https://github.com/espressif/esptool/releases/download/v5.3.1/esptool-v5.3.1-windows-amd64.zip' $flashTool
        $cli = Get-ChildItem -LiteralPath $flashTool -Recurse -Filter 'esptool.exe' | Select-Object -First 1
    }
    if (-not $cli) { throw 'esptool.exe is missing after setup.' }


    Write-Host 'Pult 4.1.0 USB update for existing FULL or STORAGE boards. No drive format.'
    Write-Host 'Save important files. Safely eject PULT and close serial monitors.'
    Write-Host 'Hold BOOT, tap RESET and release BOOT. No RESET? Reconnect USB holding BOOT, then release.'
    [void](Read-Host 'Press Enter after Windows detects the board')
    Write-Host "Detected ports: $([IO.Ports.SerialPort]::GetPortNames() -join ', ')"
    $port=(Read-Host 'Enter board COM port to update, or Enter to cancel').Trim().ToUpperInvariant()
    if (!$port) {exit 0}
    if ($port -notmatch '^COM[1-9][0-9]*$') {throw 'Invalid port'}
    $base = @('--chip','esp32s3','--port',$port,'--baud','115200','--before','no-reset')
    $table = [IO.Path]::GetTempFileName()
    try {
        Invoke-Tool $cli.FullName ($base + @('--after','no-reset-stub','read-flash','0x8000','0xc00',$table))
        $known = @('823aa45f3f79a0ada744b323fdb92c2cbd1f76e89926c850ad30bbab1a7aac83','f5441f03d8a69f1b21d64e207fbded419c5e0b3764aa365398713aa19cc7cd6f')
        $signature = (Get-FileHash $table).Hash
        if ($signature -notin $known) {throw 'Unknown partition table. Nothing written. Do not use a clean install to retry.'}
    } finally {Remove-Item -LiteralPath $table -Force}
    $write = @('0x10000',$app)
    if ($signature -eq $known[0]) { $write = @('0xe000',$selector) + $write; Write-Host 'FULL: selecting slot 0' } else {Write-Host 'STORAGE: application only'}
    Invoke-Tool $cli.FullName ($base + @('--after','hard-reset','write-flash','--compress') + $write)
    Write-Host 'Done. Reconnect USB without BOOT. Turn Bluetooth off and on, then reconnect from Pult.'
    exit 0
} catch {
    Write-Host $_.Exception.Message -ForegroundColor Red
    exit 1
}
