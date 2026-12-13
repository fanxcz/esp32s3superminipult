"""Generate the USB updater without a blank disk or partition images."""
from pathlib import Path
import hashlib,zipfile
root=Path(__file__).resolve().parents[1]
src=root/'firmware/prebuilt'
app=(src/'esp32_hid.ino.bin').read_bytes()
selector=(src/'boot_app0.bin').read_bytes()
ps=(root/'installer/Update-BLE.ps1').read_text()
assert len(app)<=0x190000 and app[0]==0xe9 and len(selector)==8192
for b in (app,selector,*[p.read_bytes() for p in (root/'layouts').glob('*.bin')]):
    assert hashlib.sha256(b).hexdigest() in ps
out=root/'dist/Pult-Update-BLE-4.1.0.zip'
out.parent.mkdir(exist_ok=True)
with zipfile.ZipFile(out,'w') as z:
    files={'data/app.bin':app,'data/boot_app0.bin':selector}
    for path in ('UPDATE-BLE.bat','Update-BLE.ps1'):
        files[path]=(root/'installer'/path).read_text().replace('\n','\r\n').encode()
    for path in ('Set-PIN.bat','Set-PIN.ps1','Disk-Mode.bat','Disk-Mode.ps1'):
        files[path]=(root/path).read_text().replace('\n','\r\n').encode()
    for name,value in files.items():
        z.writestr(zipfile.ZipInfo(name,(2026,12,12,0,0,0)),value,compress_type=zipfile.ZIP_DEFLATED)
print(out)
