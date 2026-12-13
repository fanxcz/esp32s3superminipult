import hashlib
import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools" / "flasher"))
from pult_flasher import parse_device, validate_manifest


class FlasherTest(unittest.TestCase):
    def setUp(self):
        self.device = parse_device("Connected to ESP32-S3 on COM3:\n"
                                   "Chip type: ESP32-S3\n"
                                   "MAC: 12:34:56:78:9a:bc\n"
                                   "Detected flash size: 4MB\n")

    def test_device(self):
        self.assertEqual(self.device["chip"], "esp32s3")
        self.assertEqual(self.device["flash_size"], 4194304)
        with self.assertRaises(ValueError):
            parse_device("Detected flash size: 4MB")

    def test_manifest(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            image = root / "firmware.bin"
            image.write_bytes(b"test")
            path = root / "firmware.json"
            data = {"kind": "firmware", "chip": "esp32s3",
                    "flash_size": 4194304, "offset": 0, "image": image.name,
                    "sha256": hashlib.sha256(b"test").hexdigest()}
            path.write_text(json.dumps(data))
            self.assertEqual(validate_manifest(path, self.device), image)
            for field, value in [("chip", "esp32c3"), ("offset", 4096),
                                 ("image", "../firmware.bin"), ("sha256", "bad")]:
                path.write_text(json.dumps({**data, field: value}))
                with self.assertRaises(ValueError):
                    validate_manifest(path, self.device)


if __name__ == "__main__":
    unittest.main()
