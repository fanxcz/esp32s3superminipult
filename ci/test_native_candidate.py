import hashlib
import json
from pathlib import Path
import tempfile
import unittest
import zipfile
from native_candidate import validate

SOURCE = "1" * 40
EXPECTED = {"version":"6.0.0-dev.1","protocol":6,"compiler_commit":"2"*40,"sdk_commit":"3"*40}


class CandidateAudit(unittest.TestCase):
    def make(self, path, source=SOURCE, corrupt=False):
        images = {"bootloader/bootloader.bin":(0,b"boot"),
                  "partition_table/partition-table.bin":(0x8000,b"table"),
                  "pult_native.bin":(0x10000,b"app")}
        meta = {"chip":"esp32s3","flash_size":4194304,"layout":"idf-single-app-large",
                "hardware_validated":False,"requires_full_backup":True,
                "candidate":dict(EXPECTED,source_commit=source,ble_mailbox=False),
                "files":[{"file":n,"offset":v[0],"size":len(v[1]),"sha256":hashlib.sha256(v[1]).hexdigest()}
                         for n,v in images.items()]}
        with zipfile.ZipFile(path,"w") as archive:
            for n,(_,data) in images.items():
                archive.writestr(n,b"bad" if corrupt and n=="pult_native.bin" else data)
            archive.writestr("native-manifest.json",json.dumps(meta))
            archive.writestr("flasher_args.json",json.dumps({"flash_files":{hex(v[0]):n for n,v in images.items()}}))
            archive.writestr("README.txt","development")

    def test_exact_source_and_hash(self):
        with tempfile.TemporaryDirectory() as tmp:
            path=Path(tmp)/"candidate.zip"
            self.make(path)
            self.assertEqual(validate(path,"usb",EXPECTED,SOURCE)["profile"],"usb")
            with self.assertRaises(ValueError):
                validate(path,"ble",EXPECTED,SOURCE)
            with self.assertRaises(ValueError):
                validate(path,"usb",EXPECTED,"4"*40)
            self.make(path,corrupt=True)
            with self.assertRaises(ValueError):
                validate(path,"usb",EXPECTED,SOURCE)


if __name__=="__main__":
    unittest.main()
