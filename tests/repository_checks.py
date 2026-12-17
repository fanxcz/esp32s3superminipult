"""Check maintained project metadata and key firmware integration invariants."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]


class RepositoryChecks(unittest.TestCase):
    def test_project_links_use_current_repository(self):
        for name in ("README.md", "README.ru.md", ".github/workflows/build.yml"):
            content = (ROOT / name).read_text(encoding="utf-8")
            self.assertNotIn("fanxcz/esp32s3superminipult", content, name)

    def test_candidate_versions_agree(self):
        import json
        import xml.etree.ElementTree as ET
        info = json.loads((ROOT / "updates.json").read_text(encoding="utf-8"))
        manifest = ET.parse(ROOT / "apk/AndroidManifest.xml").getroot()
        ns = "{http://schemas.android.com/apk/res/android}"
        self.assertEqual(info["versionName"], info["firmware"])
        self.assertEqual(info["versionName"], manifest.attrib[ns + "versionName"])
        self.assertEqual(str(info["versionCode"]), manifest.attrib[ns + "versionCode"])
        import tomllib
        native = ROOT / "firmware/native"
        metadata = tomllib.loads((native/"pult.toml").read_text())
        self.assertEqual(metadata["protocol"], 6)
        self.assertEqual(metadata["version"], info["firmware"])
        self.assertIn(r'\"version\":\"' + info["firmware"] + r'\",\"protocol\":6', (native/"main/hal.c").read_text(encoding="utf8"))
        source = (ROOT / "firmware/esp32_hid/esp32_hid.ino").read_text(encoding="utf-8")
        self.assertIn("FW=5.0.0", source)
        self.assertIn('USB.productName("Pult ESP32 5.0.0")', source)
        app = (ROOT / "apk/src/com/esp/pult/MainActivity.java").read_text(encoding="utf-8")
        self.assertNotIn("fanxcz/esp32s3superminipult", app)

    def test_ota_limit_matches_full_partition(self):
        import csv
        with (ROOT / "layouts/FULL.csv").open() as stream:
            partitions = list(csv.reader(stream))
        slots = [int(row[4], 0) for row in partitions if row[1] == "app"]
        self.assertEqual(slots, [0x190000, 0x190000])
        firmware = (ROOT / "apk/src/com/esp/pult/Firmware.java").read_text(encoding="utf-8")
        self.assertIn("LIMIT=0x190000", firmware)
        client = (ROOT / "apk/src/com/esp/pult/MainActivity.java").read_text(encoding="utf-8")
        self.assertIn("if(otaLimit<0)", client)

    def test_wifi_restart_does_not_reinitialize_network_stack(self):
        source = (ROOT / "espidf/src/net.c").read_text(encoding="utf-8")
        restart = source.split("void net_apply_saved(void)\n{", 1)[1].split("\n}", 1)[0]
        self.assertIn("esp_wifi_set_config(WIFI_IF_AP", restart)
        executable_lines = [line.split("//", 1)[0] for line in restart.splitlines()]
        self.assertNotIn("start_ap()", "\n".join(executable_lines))

    def test_embedded_npp_policy_matches_generated_c(self):
        policy = (ROOT / "firmware/portable/policy.npp").read_text(encoding="utf-8")
        generated = (ROOT / "firmware/portable/policy.c").read_text(encoding="utf-8")
        self.assertIn("magnitude <= 127", policy)
        self.assertIn("elapsed_ms < 3000", policy)
        self.assertIn("npp_fw_motion_allowed", generated)
        self.assertIn("npp_fw_companion_ready", generated)


if __name__ == "__main__":
    unittest.main()
