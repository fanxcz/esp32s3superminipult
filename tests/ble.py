from pathlib import Path
import re
fw=Path("firmware/esp32_hid/esp32_hid.ino").read_text()
android=Path("apk/src/com/esp/pult/BleLink.java").read_text()
setup=fw.split("static void bleSetup() {")[1].split("// ---")[0]
for channel in ("SERVICE","RX","TX"):
    uuid=re.search(r'#define NUS_'+channel+'_UUID +"([^"]+)"',fw)[1]
    assert ("NUS_" + channel + "_UUID" in setup) if channel == "SERVICE" else (uuid in setup)
    assert uuid in android
tx=setup.split("bleTx = svc.createCharacteristic(")[1].split(");")[0]
assert all(x in tx for x in ["BLEProperty::Read","BLEProperty::Notify","BLEPermission::ReadOpen"])
assert "if (!rx || !bleTx)" in setup and "if (!bleServer.start())" in setup
assert "BLE.startAdvertising()" in setup.split("onDisconnect")[1].split("});")[0]
assert 'if (!pinCode.length() || blePasskey.length() == 6) bleSetup();' in fw
assert 'BLEPermission::WriteAuthenticated' in setup
assert 'setAuthenticationMode(true, true, true)' in setup
assert 'deleteAllBonds()' in setup and 'source.getDevice().getBondState()' in android
assert "tx.getDescriptor(CCCD)" in android and "Command.checkPing(notification)" in android
print("PASS: BLE service, TX read+notify, RX, advertising restart, PIN policy and Android subscription")
