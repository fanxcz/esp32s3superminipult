# Сборка APK без Gradle: javac -> aapt2 -> d8 -> zipalign -> apksigner
$ErrorActionPreference = 'Stop'

$root      = 'D:\esp2\apk'
$jdk       = $env:JAVA_HOME
$sdk       = 'C:\Android\sdk'
$bt        = "$sdk\build-tools\34.0.0"
$androidJar= "$sdk\platforms\android-34\android.jar"
$javac     = "$jdk\bin\javac.exe"
$java      = "$jdk\bin\java.exe"
$keytool   = "$jdk\bin\keytool.exe"
$aapt2     = "$bt\aapt2.exe"
$zipalign  = "$bt\zipalign.exe"
$d8        = "$bt\lib\d8.jar"
$apksigner = "$bt\lib\apksigner.jar"

$classesDir = "$root\build\classes"
$dexDir     = "$root\build\dex"
$genDir     = "$root\build\gen"
$unsigned   = "$root\build\unsigned.apk"
$aligned    = "$root\build\aligned.apk"
$keystore   = "$root\build\debug.jks"
$outApk     = "$root\pult-esp.apk"

foreach ($d in @($classesDir,$dexDir,$genDir)) {
    if (Test-Path $d) { Remove-Item $d -Recurse -Force }
    New-Item -ItemType Directory -Force $d | Out-Null
}
foreach ($f in @($unsigned,$aligned)) { if (Test-Path $f) { Remove-Item $f -Force } }

Write-Host '1/7 resources...'
& $aapt2 compile --dir "$root\res" -o "$root\build\res.flata"
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }

Write-Host '2/7 manifest...'
& $aapt2 link -o $unsigned -I $androidJar --manifest "$root\AndroidManifest.xml" `
    --java $genDir --min-sdk-version 26 --target-sdk-version 34 "$root\build\res.flata"
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }

Write-Host '3/7 javac...'
$sources = Get-ChildItem "$root\src" -Recurse -Filter '*.java' | ForEach-Object { $_.FullName }
$generated = Get-ChildItem $genDir -Recurse -Filter '*.java' -ErrorAction SilentlyContinue | ForEach-Object { $_.FullName }
& $javac -source 11 -target 11 -encoding UTF-8 -cp $androidJar -d $classesDir ($sources + $generated)
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

Write-Host '4/7 dex...'
$classFiles = Get-ChildItem $classesDir -Recurse -Filter '*.class' | ForEach-Object { $_.FullName }
& $java -cp $d8 com.android.tools.r8.D8 --min-api 26 --output $dexDir $classFiles
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }

Write-Host '5/7 add dex...'
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$dexPath = Join-Path $dexDir 'classes.dex'
$zip = [System.IO.Compression.ZipFile]::Open($unsigned, [System.IO.Compression.ZipArchiveMode]::Update)
$entry = $zip.CreateEntry('classes.dex')
$stream = $entry.Open()
$bytes = [System.IO.File]::ReadAllBytes($dexPath)
$stream.Write($bytes, 0, $bytes.Length)
$stream.Dispose()
$zip.Dispose()

Write-Host '6/7 align+sign...'
& $zipalign -f -p 4 $unsigned $aligned
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

if (-not (Test-Path $keystore)) {
    & $keytool -genkeypair -keystore $keystore -storepass 123456 -keypass 123456 `
        -alias pultkey -dname 'CN=PULT ESP32, OU=DIY, O=Home, C=RU' `
        -validity 10000 -keyalg RSA -keysize 2048 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'keytool failed' }
}

if (Test-Path $outApk) { Remove-Item $outApk -Force }
& $java -jar $apksigner sign --ks $keystore --ks-pass pass:123456 --key-pass pass:123456 `
    --min-sdk-version 26 --out $outApk $aligned
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }

Write-Host '7/7 verify...'
& $java -jar $apksigner verify --print-certs $outApk
if ($LASTEXITCODE -ne 0) { throw 'apksigner verify failed' }

$info = Get-Item $outApk
Write-Host "APK ready: $($info.FullName) ($([math]::Round($info.Length/1KB,1)) KB)" -ForegroundColor Green
