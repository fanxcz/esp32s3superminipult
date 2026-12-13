$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Windows.Forms
Write-Host 'Use normal USB mode, not BOOT. Close serial monitors.'
Write-Host "Detected ports $([IO.Ports.SerialPort]::GetPortNames() -join ', ')"
$name = (Read-Host 'Enter the running ESP32 COM port').Trim().ToUpperInvariant()
if ($name -notmatch '^COM[1-9][0-9]*$') { throw 'Invalid COM port' }
$serial = [IO.Ports.SerialPort]::new($name,115200)
$serial.DtrEnable = $true
$serial.ReadTimeout = 2500
$serial.WriteTimeout = 1500
function Invoke-PultCommand([string]$command) {
    $serial.DiscardInBuffer()
    $serial.WriteLine($command)
    $reply = $serial.ReadLine().Trim()
    Write-Host "$command -> $reply"
    return $reply
}
try {
    $serial.Open()
    Start-Sleep -Milliseconds 1200
    $info = Invoke-PultCommand 'mouse_diag'
    if ($info -notmatch 'FW=(3\.[0123]|4\.0\.[12]|4\.1\.0)') { throw 'Expected Pult firmware 3.x or 4.x. Check port and firmware.' }
    if ($info -notmatch 'USB=connected HID=ready') { throw 'USB HID is not ready.' }
    Write-Host 'Put the cursor near the center. Release mouse buttons and do not touch the mouse during the test.'
    [void](Read-Host 'Press Enter to move the cursor right, down, left and up')
    $passed = 0
    foreach ($step in @('24 0','0 24','-24 0','0 -24')) {
        $a = [Windows.Forms.Cursor]::Position
        $result = Invoke-PultCommand "move $step"
        Start-Sleep -Milliseconds 350
        $b = [Windows.Forms.Cursor]::Position
        $dx = $b.X - $a.X
        $dy = $b.Y - $a.Y
        Write-Host "Windows dx=$dx dy=$dy"
        $xy = $step.Split(' ')
        if ($result -eq 'ok' -and [Math]::Sign($dx) -eq [Math]::Sign([int]$xy[0]) -and [Math]::Sign($dy) -eq [Math]::Sign([int]$xy[1])) { $passed++ }
    }
    [void](Invoke-PultCommand 'mouse_diag')
    Write-Host "Windows cursor test $passed/4"
    if ($passed -ne 4) { throw 'Check USB, screen edges and other pointing devices.' }
} finally {
    $serial.Dispose()
}
exit 0
