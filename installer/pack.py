"""Rebuild the direct installer with the checked-in STORAGE layout."""
from pathlib import Path
import hashlib, zipfile
base=Path(__file__).resolve().parent
repo=base.parent
images=repo/'firmware/prebuilt'
data={'app.bin':(images/'esp32_hid.ino.bin').read_bytes(),
      'boot.bin':(images/'esp32_hid.ino.bootloader.bin').read_bytes(),
      'table.bin':(repo/'layouts/STORAGE.bin').read_bytes(),
      'empty.bin':bytes([255])*0x250000}
if len(data['app.bin'])>0x190000:
    raise ValueError('Firmware exceeds partition')
script=(base/'Install.ps1').read_text()
for name,body in data.items():
    if f"'{name}' = '{hashlib.sha256(body).hexdigest()}'" not in script:
        raise ValueError(f'Update and review hash for {name}')
with zipfile.ZipFile(repo/'artifacts/Pult-Firmware-4.0-Direct.zip','w',8) as z:
    for name in ('Install.ps1','START.bat','data/table.bin','data/empty.bin','data/app.bin','data/boot.bin'):
        body=data[name[5:]] if name.startswith('data/') else (base/name).read_text().replace('\n','\r\n').encode()
        z.writestr(zipfile.ZipInfo(name,(2026,12,12,17,26,12)),body,compress_type=zipfile.ZIP_DEFLATED)
