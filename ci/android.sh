#!/usr/bin/env bash
set -euo pipefail
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
tools=${BUILD_TOOLS:-$ANDROID_HOME/build-tools/34.0.0}
a=${ANDROID_JAR:-$ANDROID_HOME/platforms/android-34/android.jar}
export PATH="$tools:$PATH"
mkdir -p "$tmp"/{classes,gen,dex,assets} dist
firmware=${PULT_TEST_FIRMWARE:-dist/full/arduino}
cp "$firmware/esp32_hid.ino.bin" "$tmp/assets/"
aapt2 compile --dir apk/res -o "$tmp/res.zip"
aapt2 link -I "$a" --manifest apk/AndroidManifest.xml --java "$tmp/gen" -A "$tmp/assets" -o "$tmp/base.apk" "$tmp/res.zip"
javac --release 11 -cp "$a" -d "$tmp/classes" $(find apk/src "$tmp/gen" -name '*.java')
jar cf "$tmp/classes.jar" -C "$tmp/classes" .
java -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 --min-api 26 --lib "$a" --output "$tmp/dex" "$tmp/classes.jar"
jar uf "$tmp/base.apk" -C "$tmp/dex" classes.dex
zipalign -f 4 "$tmp/base.apk" dist/Pult-Android-5.0.0-unsigned.apk
python3 - "$firmware" <<'PY'
import json,sys,zipfile,xml.etree.ElementTree as ET
from pathlib import Path
info=json.load(open('updates.json'))
manifest=ET.parse('apk/AndroidManifest.xml').getroot()
for field in ('versionCode','versionName'):
    assert str(info[field])==manifest.attrib['{http://schemas.android.com/apk/res/android}'+field]
with zipfile.ZipFile('dist/Pult-Android-5.0.0-unsigned.apk') as apk:
    assert apk.read('assets/esp32_hid.ino.bin')==(Path(sys.argv[1])/'esp32_hid.ino.bin').read_bytes()
PY
