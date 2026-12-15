#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
src=apk/src/com/esp/pult
bins="${PULT_TEST_FIRMWARE:-firmware/prebuilt}"
python3 tests/check.py
python3 tests/ble.py
javac -d "$tmp" "$src/PointerMotion.java" tests/PointerMotionTest.java
java -ea -cp "$tmp" com.esp.pult.PointerMotionTest
g++ -std=c++17 -O2 tests/PocketTest.cpp -o "$tmp/pocket"
(cd "$tmp" && ./pocket)
g++ -std=c++17 -O2 tests/DriveTest.cpp -o "$tmp/drive"
for blocks in 192 592; do
    "$tmp/drive" "$blocks" "$tmp/pult.img"
    if [[ $blocks == 192 ]]; then n=667136; else n=2097152; fi
    head -c "$n" /dev/urandom > "$tmp/original"
    mcopy -i "$tmp/pult.img" "$tmp/original" ::FILE.DAT
    "$tmp/drive" "$blocks" "$tmp/mounted.img" "$tmp/pult.img"
    mcopy -o -i "$tmp/mounted.img" ::FILE.DAT "$tmp/readback"
    cmp "$tmp/original" "$tmp/readback"
    echo "PASS: $n bytes FAT12"
done
javac -d "$tmp" "$src"/{Lang,Translations,PreferencesFile,Firmware,ScreenServer,LocalAddress}.java tests/{PreferencesTest,LanguageTest,OtaTest,ScreenTest}.java
java -cp "$tmp" com.esp.pult.LanguageTest
java -ea -cp "$tmp" com.esp.pult.PreferencesTest
java -cp "$tmp" com.esp.pult.OtaTest "$bins/esp32_hid.ino.bin" "$bins/esp32_hid.ino.bootloader.bin"
timeout 20 java -cp "$tmp" com.esp.pult.ScreenTest
jarfile="${ANDROID_JAR:-${ANDROID_HOME:-}/platforms/android-34/android.jar}"
javac -d "$tmp" "$src"/{Command,CommandQueue,PadKeys,PanelFile,TextPlan}.java tests/{PadTest,PanelFileTest,TextPlanTest}.java -sourcepath "$tmp" -classpath "$tmp:$jarfile"
java -ea -cp "$tmp:$jarfile" com.esp.pult.PadTest
java -ea -cp "$tmp:$jarfile" com.esp.pult.TextPlanTest
java -ea -cp "$tmp:$jarfile" com.esp.pult.PanelFileTest
sha256sum -c SHA256SUMS
