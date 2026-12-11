$root = Split-Path -Parent $PSScriptRoot
& (Join-Path $root 'build.ps1') -Mode apk
exit $LASTEXITCODE
