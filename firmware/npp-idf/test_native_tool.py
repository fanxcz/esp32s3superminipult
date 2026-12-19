import hashlib
import json
from pathlib import Path
import tempfile
import unittest
import zipfile
from native_tool import bundle


class NativeBundleTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.build = self.root / "build"
        self.build.mkdir()
        self.files = {
            "0x0": "bootloader/bootloader.bin",
            "0x8000": "partition_table/partition-table.bin",
            "0x10000": "pult_npp_idf.bin",
        }
        for name in self.files.values():
            path = self.build / name
            path.parent.mkdir(parents=True, exist_ok=True)
            data = bytearray(24)
            data[0] = 0xE9
            data[3] = 0x20
            data[12] = 9
            path.write_bytes(data)
        self.write_map()
        self.out = self.root / "firmware.zip"

    def write_map(self, chip="esp32s3"):
        (self.build / "flasher_args.json").write_text(json.dumps({
            "extra_esptool_args": {"chip": chip}, "flash_files": self.files
        }))

    def test_valid(self):
        bundle(self.build, self.out)
        with zipfile.ZipFile(self.out) as archive:
            manifest = json.loads(archive.read("native-manifest.json"))
            self.assertFalse(manifest["hardware_validated"])
            self.assertEqual(len(manifest["files"]), 3)
            for entry in manifest["files"]:
                self.assertEqual(hashlib.sha256(archive.read(entry["file"])).hexdigest(), entry["sha256"])

    def test_reproducible_metadata(self):
        first = bundle(self.build, self.out).read_bytes()
        self.files = dict(reversed(list(self.files.items())))
        self.write_map()
        self.assertEqual(first, bundle(self.build, self.out).read_bytes())
        with zipfile.ZipFile(self.out) as archive:
            for entry in archive.infolist():
                self.assertEqual(entry.date_time, (1980, 1, 1, 0, 0, 0))
                self.assertEqual(entry.external_attr >> 16, 0o100644)

    def test_wrong_chip(self):
        self.write_map("esp32c3")
        with self.assertRaises(ValueError):
            bundle(self.build, self.out)

    def test_overlapping(self):
        (self.build / self.files["0x0"]).write_bytes(bytes(0x9000))
        with self.assertRaises(ValueError):
            bundle(self.build, self.out)

    def test_outside_flash(self):
        self.files["0x400000"] = self.files.pop("0x10000")
        self.write_map()
        with self.assertRaises(ValueError):
            bundle(self.build, self.out)

    def test_wrong_app_header(self):
        (self.build / "pult_npp_idf.bin").write_bytes(b"bad")
        with self.assertRaises(ValueError):
            bundle(self.build, self.out)


if __name__ == "__main__":
    unittest.main()
