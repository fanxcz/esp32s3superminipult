param([string]$FilePath='')
$ErrorActionPreference='Stop'
if (-not $FilePath) {
    Add-Type -AssemblyName System.Windows.Forms
    $dialog = New-Object System.Windows.Forms.OpenFileDialog
    $dialog.Filter='Presentations|*.pptx;*.ppt;*.pdf;*.odp;*.html|All files|*.*'
    if ($dialog.ShowDialog() -ne 'OK') {exit}
    $FilePath=$dialog.FileName
}
$item=Get-Item -LiteralPath $FilePath
if ($item.PSIsContainer) { throw 'Choose a single file' }
Write-Host ("{0}   {1} bytes" -f $item.Name,$item.Length)
foreach ($mode in @('FULL','STORAGE')) {
    $limit = if ($mode -eq 'FULL') {667136} else {2097152}
    if ($item.Length -le $limit) {
        Write-Host "$mode - fits on an empty drive ($limit bytes)." -ForegroundColor Green
    } else {
        Write-Host "$mode - too large ($limit bytes)." -ForegroundColor Yellow
    }
}
Write-Host 'Also check free space in Explorer. Copy the file to the PC before editing.'
