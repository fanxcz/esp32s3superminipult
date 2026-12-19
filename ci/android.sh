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
cp panels/studio.json "$tmp/assets/"
manifest=apk/AndroidManifest.xml
apk=dist/Pult-Android-6.0.0-dev-unsigned.apk
if [[ "${PULT_NATIVE_CANDIDATE:-0}" == 1 ]]; then
  manifest="$tmp/AndroidManifest.xml"
  apk=dist/Pult-Android-6.0.0-dev-unsigned.apk
  python3 ci/native_android_manifest.py "$manifest"
fi
preview_flags=()
if [[ "${PULT_ANDROID_PREVIEW:-0}" == 1 ]]; then
  [[ "${PULT_NATIVE_CANDIDATE:-0}" == 1 ]] || exit 2
  apk=dist/Pult-Android-6.0.0-preview-unsigned.apk
  # Keep the Java namespace while giving local installs a separate data directory.
  preview_flags=(--rename-manifest-package com.esp.pult.preview)
fi
aapt2 compile --dir apk/res -o "$tmp/res.zip"
aapt2 link "${preview_flags[@]}" -I "$a" --manifest "$manifest" --java "$tmp/gen" -A "$tmp/assets" -o "$tmp/base.apk" "$tmp/res.zip"
javac --release 11 -cp "$a" -d "$tmp/classes" $(find apk/src "$tmp/gen" -name '*.java')
jar cf "$tmp/classes.jar" -C "$tmp/classes" .
java -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 --min-api 26 --lib "$a" --output "$tmp/dex" "$tmp/classes.jar"
jar uf "$tmp/base.apk" -C "$tmp/dex" classes.dex
zipalign -f 4 "$tmp/base.apk" "$apk"
aapt2 dump badging "$apk" > "$tmp/badging.txt"
if [[ "${PULT_NATIVE_CANDIDATE:-0}" == 1 ]]; then
  grep -F "versionCode='63'" "$tmp/badging.txt"
  grep -F "versionName='6.0.0-dev.3'" "$tmp/badging.txt"
fi
python3 - "$firmware" "$apk" <<'PY'
import json,sys,zipfile,xml.etree.ElementTree as ET
from pathlib import Path
info=json.load(open('updates.json'))
manifest=ET.parse('apk/AndroidManifest.xml').getroot()
for field in ('versionCode','versionName'):
    assert str(info[field])==manifest.attrib['{http://schemas.android.com/apk/res/android}'+field]
with zipfile.ZipFile(sys.argv[2]) as apk:
    assert apk.read('assets/esp32_hid.ino.bin')==(Path(sys.argv[1])/'esp32_hid.ino.bin').read_bytes()
PY
