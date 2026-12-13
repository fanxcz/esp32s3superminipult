#!/usr/bin/env bash
set -euo pipefail
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
tools=${BUILD_TOOLS:-$ANDROID_HOME/build-tools/34.0.0}
a=${ANDROID_JAR:-$ANDROID_HOME/platforms/android-34/android.jar}
export PATH="$tools:$PATH"
mkdir -p "$tmp"/{classes,gen,dex} dist
aapt2 compile --dir apk/res -o "$tmp/res.zip"
aapt2 link -I "$a" --manifest apk/AndroidManifest.xml --java "$tmp/gen" -A firmware/prebuilt -o "$tmp/base.apk" "$tmp/res.zip"
javac --release 11 -cp "$a" -d "$tmp/classes" $(find apk/src "$tmp/gen" -name '*.java')
jar cf "$tmp/classes.jar" -C "$tmp/classes" .
java -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 --min-api 26 --lib "$a" --output "$tmp/dex" "$tmp/classes.jar"
jar uf "$tmp/base.apk" -C "$tmp/dex" classes.dex
zipalign -f 4 "$tmp/base.apk" dist/unsigned.apk
apk=artifacts/Pult-Android-4.0.2.apk
java -jar "$tools/lib/apksigner.jar" verify --print-certs "$apk" | grep -F 'certificate SHA-256 digest: 0a7635d04aa0103eb392788b16ec2f09fdcb2c7157e71036b57bc6d6a251011a'
python3 - <<'PY'
import json,zipfile,xml.etree.ElementTree as ET
info=json.load(open('updates.json'))
manifest=ET.parse('apk/AndroidManifest.xml').getroot()
for field in ('versionCode','versionName'):
    assert str(info[field])==manifest.attrib['{http://schemas.android.com/apk/res/android}'+field]
with zipfile.ZipFile('artifacts/Pult-Android-4.0.2.apk') as apk:
    for name in apk.namelist():
        if name.startswith('assets/'):
            assert apk.read(name)==open('firmware/prebuilt/'+name[7:],'rb').read()
PY
