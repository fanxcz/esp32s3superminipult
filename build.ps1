param(
    [ValidateSet('auto', 'apk', 'install', 'all', 'firmware', 'flash')]
    [string]$Mode = 'auto',
    [string]$UploadPort = '',
    [string]$Layout = ''
)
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

function Find-Jdk {
    $fromPath = Get-Command javac.exe -ErrorAction SilentlyContinue | Select-Object -First 1
    $pathJdk = if ($fromPath) { Split-Path -Parent (Split-Path -Parent $fromPath.Source) }
    $localJdk = Join-Path $tools 'jdk-17'
    $studio = Join-Path $env:ProgramFiles 'Android\Android Studio\jbr'
    foreach ($candidate in @($env:JAVA_HOME, $studio, $pathJdk, $localJdk)) {
        if (-not $candidate) { continue }
        $compiler = Join-Path $candidate 'bin\javac.exe'
        $archiver = Join-Path $candidate 'bin\jar.exe'
        if ((Test-Path -LiteralPath $compiler) -and (Test-Path -LiteralPath $archiver)) {
            $version = & $compiler -version
            if ($version -match 'javac ([0-9]+)' -and [int]$Matches[1] -eq 17) { return $candidate }
        }
    }

    $work = Join-Path $tools ('jdk-extract-' + [Guid]::NewGuid().ToString('N'))
    try {
        # The x64 version also runs on Windows on ARM through x64 emulation.
        Get-Archive 'https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse' $work
        $jdk = Get-ChildItem -LiteralPath $work -Directory | Where-Object {
            Test-Path -LiteralPath (Join-Path $_.FullName 'bin\javac.exe')
        } | Select-Object -First 1
        if (-not $jdk) { throw 'The downloaded JDK does not contain javac.exe.' }
        if (Test-Path -LiteralPath $localJdk) { throw "Invalid cached JDK at $localJdk. Move it away and retry." }
        Move-Item -LiteralPath $jdk.FullName -Destination $localJdk
        return $localJdk
    } finally {
        if (Test-Path -LiteralPath $work) { Remove-Item -LiteralPath $work -Recurse -Force }
    }
}

function Find-Sdk {
    $default = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
    $sdk = @($env:ANDROID_SDK_ROOT, $env:ANDROID_HOME, $default, 'C:\Android\sdk') |
        Where-Object { $_ -and (Test-Path -LiteralPath (Join-Path $_ 'platforms\android-34\android.jar')) } |
        Select-Object -First 1
    if ($sdk) { return $sdk }
    if ($env:ANDROID_SDK_ROOT) { return $env:ANDROID_SDK_ROOT }
    if ($env:ANDROID_HOME) { return $env:ANDROID_HOME }
    return $default
}

function Install-SdkPackages {
    param([string]$Sdk, [switch]$NeedAdb)
    $packages = @()
    if (-not (Test-Path -LiteralPath (Join-Path $Sdk 'platforms\android-34\android.jar'))) {
        $packages += 'platforms;android-34'
    }
    if (-not (Test-Path -LiteralPath (Join-Path $Sdk 'build-tools\34.0.0\aapt2.exe'))) {
        $packages += 'build-tools;34.0.0'
    }
    if ($NeedAdb -and -not (Test-Path -LiteralPath (Join-Path $Sdk 'platform-tools\adb.exe'))) {
        $packages += 'platform-tools'
    }
    if ($packages.Count -eq 0) { return }
    $manager = Join-Path $Sdk 'cmdline-tools\latest\bin\sdkmanager.bat'
    if (-not (Test-Path -LiteralPath $manager)) {
        $cliRoot = Join-Path $tools 'android-command-line'
        $manager = Join-Path $cliRoot 'cmdline-tools\bin\sdkmanager.bat'
        if (-not (Test-Path -LiteralPath $manager)) {
            Get-Archive 'https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip' $cliRoot
        }
    }
    Write-Host 'Android SDK setup. Accept the licenses in this window when prompted.'
    New-Item -ItemType Directory -Force $Sdk | Out-Null
    Invoke-Tool $manager (@("--sdk_root=$Sdk", '--install') + $packages)
}

function Build-Apk {
    $env:JAVA_HOME = Find-Jdk
    $sdk = Find-Sdk
    Install-SdkPackages $sdk -NeedAdb:($Mode -eq 'auto' -or $Mode -eq 'install')
    $assets = Join-Path $dist 'firmware'
    if (-not (Test-Path -LiteralPath (Join-Path $assets 'esp32_hid.ino.bin'))) { throw 'Build the current firmware before the APK.' }
    $apkRoot = Join-Path $root 'apk'
    $bt = Join-Path $sdk 'build-tools\34.0.0'
    $androidJar = Join-Path $sdk 'platforms\android-34\android.jar'
    $jdkBin = Join-Path $env:JAVA_HOME 'bin'
    $stage = Join-Path $dist ('.apk-' + [Guid]::NewGuid().ToString('N'))
    $classes = Join-Path $stage 'classes'
    $generated = Join-Path $stage 'generated'
    $dex = Join-Path $stage 'dex'
    $resources = Join-Path $stage 'resources.zip'
    $base = Join-Path $stage 'base.apk'
    $aligned = Join-Path $stage 'aligned.apk'
    $signed = Join-Path $stage 'signed.apk'
    $output = Join-Path $dist 'Pult-Android-6.0.0-dev.2.apk'
    $keystore = Join-Path $root 'signing\debug.jks'
    if (-not (Test-Path -LiteralPath $keystore)) {
        $signing = Join-Path $tools 'development-signing'
        New-Item -ItemType Directory -Force $signing | Out-Null
        $keystore = Join-Path $signing 'debug.jks'
        if (-not (Test-Path -LiteralPath $keystore)) {
            Invoke-Tool (Join-Path $jdkBin 'keytool.exe') @('-genkeypair', '-keystore', $keystore,
                '-storepass', '123456', '-keypass', '123456', '-alias', 'pultkey',
                '-dname', 'CN=PULT ESP32 Development', '-validity', '10000', '-keyalg', 'RSA', '-keysize', '2048')
        }
        Write-Host 'Using the local development key. For updates to the bundled APK, use the original private key.'
    }
    New-Item -ItemType Directory -Force $classes, $generated, $dex | Out-Null
    try {
        Write-Host '[1/5] Android resources'
        Invoke-Tool (Join-Path $bt 'aapt2.exe') @('compile', '--dir', (Join-Path $apkRoot 'res'), '-o', $resources)
        Invoke-Tool (Join-Path $bt 'aapt2.exe') @('link', '-I', $androidJar, '--manifest',
            (Join-Path $apkRoot 'AndroidManifest.xml'), '--java', $generated, '-A', $assets, '-o', $base, $resources)
        Write-Host '[2/5] Java'
        $sources = @(Get-ChildItem -LiteralPath (Join-Path $apkRoot 'src'), $generated -Recurse -Filter '*.java' |
            ForEach-Object { $_.FullName })
        Invoke-Tool (Join-Path $jdkBin 'javac.exe') (@('--release', '11', '-encoding', 'UTF-8',
            '-cp', $androidJar, '-d', $classes) + $sources)
        $classesJar = Join-Path $stage 'classes.jar'
        Invoke-Tool (Join-Path $jdkBin 'jar.exe') @('cf', $classesJar, '-C', $classes, '.')
        Write-Host '[3/5] DEX'
        $java = Join-Path $jdkBin 'java.exe'
        Invoke-Tool $java @('-cp', (Join-Path $bt 'lib\d8.jar'), 'com.android.tools.r8.D8',
            '--min-api', '26', '--lib', $androidJar, '--output', $dex, $classesJar)
        Invoke-Tool (Join-Path $jdkBin 'jar.exe') @('uf', $base, '-C', $dex, 'classes.dex')
        Write-Host '[4/5] Align and sign'
        Invoke-Tool (Join-Path $bt 'zipalign.exe') @('-f', '4', $base, $aligned)
        $signer = Join-Path $bt 'lib\apksigner.jar'
        Invoke-Tool $java @('-jar', $signer, 'sign', '--ks', $keystore, '--ks-key-alias', 'pultkey',
            '--ks-pass', 'pass:123456', '--key-pass', 'pass:123456', '--out', $signed, $aligned)
        Write-Host '[5/5] Verify APK'
        Invoke-Tool $java @('-jar', $signer, 'verify', $signed)
        Move-Item -LiteralPath $signed -Destination $output -Force
        Write-Host "APK ready: $output" -ForegroundColor Green
    } finally {
        Remove-Item -LiteralPath $stage -Recurse -Force
    }
    if ($Mode -eq 'auto' -or $Mode -eq 'install') { Install-App $sdk $output }
}

function Install-App {
    param([string]$Sdk, [string]$Apk)
    $adb = Join-Path $Sdk 'platform-tools\adb.exe'
    $lines = @(& $adb devices)
    if ($LASTEXITCODE -ne 0) { throw 'adb devices failed.' }
    $targets = @($lines | ForEach-Object { if ($_ -match '^([^\s]+)\s+device\s*$') { $Matches[1] } })
    if ($targets.Count -ne 1) {
        $message = 'Connect one USB debugging device or start one Android emulator. Approve USB debugging on the phone.'
        if ($env:ANDROID_SERIAL -and $targets -contains $env:ANDROID_SERIAL) {
            $targets = @($env:ANDROID_SERIAL)
        } elseif ($Mode -eq 'install') {
            throw $message
        } else {
            Write-Host $message
            return
        }
    }
    Invoke-Tool $adb @('-s', $targets[0], 'install', '-r', $Apk)
    Invoke-Tool $adb @('-s', $targets[0], 'shell', 'am', 'start', '-W', '-n', 'com.esp.pult/.NativeV6Activity')
}

function Build-Firmware {
    $installed = Get-Command arduino-cli.exe -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($installed) {
        $cli = $installed.Source
    } else {
        $cliRoot = Join-Path $tools 'arduino-cli'
        $cli = Join-Path $cliRoot 'arduino-cli.exe'
        if (-not (Test-Path -LiteralPath $cli)) {
            Get-Archive 'https://downloads.arduino.cc/arduino-cli/arduino-cli_latest_Windows_64bit.zip' $cliRoot
        }
    }
    if (-not (Test-Path -LiteralPath $cli)) { throw 'arduino-cli.exe is missing after setup.' }
    $env:ARDUINO_DIRECTORIES_DATA = Join-Path $tools 'arduino-data'
    $env:ARDUINO_DIRECTORIES_DOWNLOADS = Join-Path $tools 'arduino-downloads'
    $env:ARDUINO_DIRECTORIES_USER = Join-Path $tools 'arduino-user'
    $index = 'https://espressif.github.io/arduino-esp32/package_esp32_index.json'
    $env:ARDUINO_BOARD_MANAGER_ADDITIONAL_URLS = $index
    $core = '4.0.0'
    $library = Join-Path $env:ARDUINO_DIRECTORIES_USER 'libraries\WebSockets\library.properties'
    $coreReady = Test-Path -LiteralPath (Join-Path $env:ARDUINO_DIRECTORIES_DATA "packages\esp32\hardware\esp32\$core\boards.txt")
    $libReady = (Test-Path -LiteralPath $library) -and
        (Select-String -LiteralPath $library -Pattern '^version=2\.7\.2$' -Quiet)
    if (-not ($coreReady -and $libReady)) {
        Invoke-Tool $cli @('core', 'update-index')
        if (-not $coreReady) { Invoke-Tool $cli @('core', 'install', "esp32:esp32@$core") }
        if (-not $libReady) { Invoke-Tool $cli @('lib', 'install', 'WebSockets@2.7.2') }
    }
    $fqbn = 'esp32:esp32:esp32s3:USBMode=default,CDCOnBoot=default,UploadMode=cdc,PSRAM=disabled,FlashSize=4M,PartitionScheme=min_spiffs'
    $sketch = Join-Path $root 'firmware\esp32_hid'
    $output = Join-Path $dist 'firmware'
    $stage = Join-Path $dist ('.firmware-' + [Guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Force $output, $stage | Out-Null
    try {
        Invoke-Tool $cli @('compile', '--fqbn', $fqbn, '--build-path', $stage, '--export-binaries=false', '--jobs', '4', $sketch)
        $files = @('esp32_hid.ino.bootloader.bin', 'esp32_hid.ino.partitions.bin', 'boot_app0.bin', 'esp32_hid.ino.bin')
        foreach ($image in $files) {
            Copy-Item -LiteralPath (Join-Path $stage $image) -Destination $output -Force
        }
        Write-Host "Firmware ready: $output" -ForegroundColor Green
    } finally {
        Remove-Item -LiteralPath $stage -Recurse -Force
    }
}

function Flash-Firmware {
    if ($UploadPort -notmatch '^COM[1-9][0-9]*$') {
        throw 'Specify a COM port, for example build_all.bat flash COM4.'
    }
    $files = @('esp32_hid.ino.bootloader.bin', 'esp32_hid.ino.partitions.bin', 'boot_app0.bin', 'esp32_hid.ino.bin')
    $images = Join-Path $dist 'firmware'
    $missing = @($files | Where-Object { -not (Test-Path -LiteralPath (Join-Path $images $_)) })
    if ($missing.Count -ne 0) { throw 'Current firmware missing. Run build_all.bat firmware first. Legacy images will not be flashed.' }
    foreach ($image in $files) {
        if (-not (Test-Path -LiteralPath (Join-Path $images $image))) {
            throw 'Firmware image is missing. Run build_all.bat firmware first.'
        }
    }

    $flashTool = Join-Path $tools 'esptool-5.3.1'
    $cli = Get-ChildItem -LiteralPath $flashTool -Recurse -Filter 'esptool.exe' -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if (-not $cli) {
        Get-Archive 'https://github.com/espressif/esptool/releases/download/v5.3.1/esptool-v5.3.1-windows-amd64.zip' $flashTool
        $cli = Get-ChildItem -LiteralPath $flashTool -Recurse -Filter 'esptool.exe' | Select-Object -First 1
    }
    if (-not $cli) { throw 'esptool.exe is missing after setup.' }
    if (-not $Layout) {
        $Layout = (Read-Host 'Choose FULL (651.5 KiB with OTA) or STORAGE (2 MiB, USB updates only)').Trim().ToUpperInvariant()
    }
    if ($Layout -notin @('FULL','STORAGE')) {throw 'Cancelled'}
    $bins = @($files | ForEach-Object { Join-Path $images $_ })
    $bins[1] = Join-Path $root "layouts\$Layout.bin"
    if ((Get-Item -LiteralPath $bins[3]).Length -gt 0x190000) {throw 'Application too large for 1600 KiB partition'}
    $table = [IO.File]::ReadAllBytes($bins[1])
    if ($table.Length -ne 3072) {throw 'Bad layout file'}
    $backupFolder = Join-Path $root 'backups'
    New-Item -ItemType Directory -Force $backupFolder | Out-Null
    $backup = Join-Path $backupFolder ("ESP32S3-{0}-{1}.bin" -f (Get-Date -Format yyyyMMdd-HHmmss),[Guid]::NewGuid().ToString('N').Substring(0,6))
    Write-Host "Step 1: saving a private 4 MiB backup to $backup"
    $baseArgs = @('--chip','esp32s3','--port',$UploadPort,'--baud','115200','--before','no-reset')
    $parts = $backup + '.parts'
    New-Item -ItemType Directory -Path $parts | Out-Null
    $rom = $false
    $size = 262144
    for ($i=0; $i -lt 16; $i++) {
        $rom = $false
        $offset = $i * $size
        $chunk = Join-Path $parts ("{0:D2}.bin" -f $i)
        $ok = $false
        for ($attempt=1; $attempt -le 3; $attempt++) {
            Write-Host ("Backup {0}/16 at 0x{1:X6}, attempt {2}, ROM={3}" -f ($i+1),$offset,$attempt,$rom)
            $options = if ($rom) { @('--no-stub','--after','no-reset') } else { @('--after','no-reset-stub') }
            $readArgs = $baseArgs + $options + @('read-flash','--flash-size','4MB',"$offset","$size",$chunk)
            & $cli.FullName @readArgs
            if ($LASTEXITCODE -eq 0 -and (Test-Path -LiteralPath $chunk) -and (Get-Item -LiteralPath $chunk).Length -eq $size) {
                $ok=$true
                break
            }
            if (Test-Path -LiteralPath $chunk) {Remove-Item -LiteralPath $chunk -Force}
            if ($attempt -lt 3) {
                Write-Host "Previous blocks saved. Hold BOOT, tap RESET and release BOOT on the SAME board." -ForegroundColor Yellow
                Write-Host "No RESET? Reconnect this board while holding BOOT, then release BOOT."
                $answer = Read-Host "After $UploadPort reappears press Enter to retry in slow ROM mode, or type Q to quit"
                if ($answer -eq 'Q') {throw 'Cancelled before writing.'}
                $rom=$true
            }
        }
        if (-not $ok) {throw "Backup failed at block $($i+1). No flash writes performed."}
    }
    $stream=[IO.File]::Open($backup+'.partial',[IO.FileMode]::CreateNew,[IO.FileAccess]::Write)
    try {
        for ($j=0; $j -lt 16; $j++){
            $data=[IO.File]::ReadAllBytes((Join-Path $parts ("{0:D2}.bin" -f $j)))
            if ($data.Length -ne $size) {throw 'Incomplete block. No flash writes performed.'}
            $stream.Write($data,0,$data.Length)
        }
    } finally { $stream.Dispose() }
    Invoke-Tool $cli.FullName ($baseArgs + @('--after','no-reset','verify-flash','0x0',($backup+'.partial')))
    [IO.File]::Move($backup+'.partial',$backup)
    Write-Host 'Backup complete: 16/16. Keep this file private.' -ForegroundColor Green
    $old = [IO.File]::ReadAllBytes($backup)
    if ($old.Length -ne 4194304) {throw 'Backup incomplete. Flash was not modified.'}
    $same = $true
    for ($i=0; $i -lt $table.Length; $i++) {
        if ($old[0x8000+$i] -ne $table[$i]) { $same = $false; break }
    }
    $extra = @()
    if (-not $same) {
        Write-Host "New layout $Layout will ERASE the internal PULT drive and replace the old firmware." -ForegroundColor Yellow
        if ((Read-Host 'Type ERASE to continue or press Enter to cancel') -cne 'ERASE') {throw 'No changes made'}
        $blank = Join-Path $dist "$Layout.blank"
        $length = if ($Layout -eq 'STORAGE') {0x250000} else {0xc0000}
        $start = if ($Layout -eq 'STORAGE') {'0x1a0000'} else {'0x330000'}
        $block = [byte[]](@(255) * 4096)
        $file = [IO.File]::Create($blank)
        try {
            for ($n=0; $n -lt $length; $n+=4096) { $file.Write($block,0,4096) }
        } finally { $file.Dispose() }
        $extra = @($start,$blank)
    } else {Write-Host 'Same layout: preserving PULT data.'}
    Write-Host 'Step 2: On the SAME board hold BOOT, tap RESET and release BOOT again.'
    Write-Host 'No RESET? Reconnect this board with BOOT held, then release BOOT.'
    [void](Read-Host "After the same port $UploadPort reappears press Enter. If it changed, cancel with Ctrl+C")
    $writeArgs = $baseArgs + @('--after','hard-reset','write-flash',
        '--flash-mode','keep','--flash-freq','keep','--flash-size','keep',
        '0x0',$bins[0],'0x8000',$bins[1],'0xe000',$bins[2],'0x10000',$bins[3]) + $extra
    Invoke-Tool $cli.FullName $writeArgs
    Write-Host "Installed $Layout on $UploadPort. Reconnect USB without BOOT." -ForegroundColor Green
}

try {
    New-Item -ItemType Directory -Force $dist, $tools | Out-Null
    if ($Mode -in @('firmware', 'all', 'auto', 'apk', 'install')) { Build-Firmware }
    if ($Mode -in @('auto', 'apk', 'install', 'all')) { Build-Apk }
    if ($Mode -eq 'flash') { Flash-Firmware }
    exit 0
} catch {
    Write-Host $_.Exception.Message -ForegroundColor Red
    exit 1
}
