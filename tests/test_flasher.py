import hashlib
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch
import struct
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools" / "flasher"))
from pult_flasher import parse_device, validate_manifest, save_backup, write_native_bundle
from native_bundle import load_bundle


class FlasherTest(unittest.TestCase):
    def setUp(self):
        self.device = parse_device("Connected to ESP32-S3 on COM3:\n"
                                   "Chip type: ESP32-S3\n"
                                   "MAC: 12:34:56:78:9a:bc\n"
                                   "Detected flash size: 4MB\n")

    def test_two_backup_reads(self):
        with tempfile.TemporaryDirectory() as directory:
            calls=[]
            def tool(port,*args):
                calls.append(args)
                Path(args[-1]).write_bytes(b"x"*4194304)
                return ""
            with patch("pult_flasher.esptool",side_effect=tool), patch("pult_flasher.inspect",return_value=self.device):
                manifest=save_backup("COM3",Path(directory),self.device)
                self.assertEqual(len(calls),2)
                self.assertEqual(json.loads(manifest.read_text())["verified_reads"],2)

    def test_native_zip(self):
        with tempfile.TemporaryDirectory() as directory:
            path=Path(directory)/"native.zip"
            app=bytearray(24);app[0]=0xe9;app[3]=0x20;app[12]=9
            table=struct.pack("<HBBII16sI",0x50aa,0,0,0x10000,0x300000,b"factory",0)
            images={0:("bootloader/bootloader.bin",bytes(app)),0x8000:("partition_table/partition-table.bin",table),0x10000:("pult_native.bin",bytes(app))}
            manifest={"kind":"experimental-idf-multi-image","chip":"esp32s3","flash_size":4194304,
                      "layout":"idf-single-app-large","requires_full_backup":True,
                      "candidate":{"board":"esp32s3","flash_bytes":4194304,"protocol":6,"version":"6.0.0-dev.1"},
                      "files":[{"file":n,"offset":o,"size":len(b),"sha256":hashlib.sha256(b).hexdigest()} for o,(n,b) in images.items()]}
            with zipfile.ZipFile(path,"w") as z:
                for n,b in images.values():z.writestr(n,b)
                z.writestr("native-manifest.json",json.dumps(manifest))
                z.writestr("flasher_args.json",json.dumps({"extra_esptool_args":{"chip":"esp32s3"},"flash_files":{hex(o):n for o,(n,_) in images.items()}}))
                z.writestr("README.txt","development")
            digest=hashlib.sha256(path.read_bytes()).hexdigest()
            self.assertEqual(len(load_bundle(path,digest)[1]),3)
            # A matching offset in a data partition is not an executable slot.
            with zipfile.ZipFile(path) as src:
                contents = {n: src.read(n) for n in src.namelist()}
            table_name = "partition_table/partition-table.bin"
            wrong = bytearray(contents[table_name])
            wrong[2] = 1
            contents[table_name] = bytes(wrong)
            meta = json.loads(contents["native-manifest.json"])
            next(i for i in meta["files"] if i["file"] == table_name)["sha256"] = hashlib.sha256(wrong).hexdigest()
            contents["native-manifest.json"] = json.dumps(meta).encode()
            invalid = path.with_name("wrong-slot.zip")
            with zipfile.ZipFile(invalid,"w") as archive:
                for name, data in contents.items():
                    archive.writestr(name,data)
            with self.assertRaisesRegex(ValueError, "factory application"):
                load_bundle(invalid,hashlib.sha256(invalid.read_bytes()).hexdigest())
            with self.assertRaises(ValueError):load_bundle(path,"0"*64)
            with patch("pult_flasher.inspect",return_value=self.device), patch("pult_flasher.save_backup") as backup, patch("builtins.input",return_value="NO"):
                with self.assertRaises(RuntimeError):write_native_bundle("COM3",path,digest,Path(directory))
                backup.assert_not_called()

    def test_clean_native_storage(self):
        with tempfile.TemporaryDirectory() as directory:
            app=bytearray(24);app[0]=0xe9;app[3]=0x20;app[12]=9
            table=b"".join(struct.pack("<HBBII16sI",0x50aa,k,t,o,n,label,0)
                           for k,t,o,n,label in [(0,0,0x10000,0x160000,b"factory"),(1,0x81,0x170000,0x280000,b"nppfat")])
            images={0:("bootloader/bootloader.bin",bytes(app)),0x8000:("partition_table/partition-table.bin",table),
                    0x10000:("pult_native.bin",bytes(app)),0x170000:("nppfat.bin",b"fat")}
            manifest={"kind":"experimental-idf-multi-image","chip":"esp32s3","flash_size":4194304,
                      "layout":"idf-native-fat-factory","requires_full_backup":True,
                      "candidate":{"board":"esp32s3","flash_bytes":4194304,"protocol":6,"version":"6.0.0-dev.1"},
                      "files":[{"file":n,"offset":o,"size":len(b),"sha256":hashlib.sha256(b).hexdigest()} for o,(n,b) in images.items()]}
            path=Path(directory)/"native.zip"
            with zipfile.ZipFile(path,"w") as archive:
                for n,b in images.values():archive.writestr(n,b)
                archive.writestr("native-manifest.json",json.dumps(manifest))
                archive.writestr("flasher_args.json",json.dumps({"extra_esptool_args":{"chip":"esp32s3"},"flash_files":{hex(o):n for o,(n,_) in images.items()}}))
                archive.writestr("README.txt","development")
            digest=hashlib.sha256(path.read_bytes()).hexdigest()
            with patch("pult_flasher.inspect",return_value=self.device), patch("pult_flasher.save_backup",return_value="backup") as backup, patch("builtins.input",return_value="FLASH"), patch("pult_flasher.esptool",return_value="OK") as tool:
                write_native_bundle("COM3",path,digest,Path(directory),erase_all=True)
                backup.assert_called_once()
                self.assertIn("--erase-all",tool.call_args.args)
                self.assertIn("0x170000",tool.call_args.args)
    def test_conflicting_probes(self):
        record = "Chip type: ESP32-S3 (QFN56)\nDetected flash size: 4MB\nMAC: 12:34:56:78:9a:bc\n"
        self.assertEqual(parse_device(record + record),self.device)
        for extra in ("MAC: 12:34:56:78:9a:bd", "Chip type: ESP32-C3",
                      "Chip type: ESP32-C5", "Detected flash size: 8MB"):
            with self.assertRaises(ValueError):
                parse_device(record + extra)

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
