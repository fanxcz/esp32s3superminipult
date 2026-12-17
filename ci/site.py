"""Build the static installer from the exact published direct-install images."""
import json, hashlib, zipfile, shutil
from pathlib import Path
out=Path('dist/web')
if out.exists(): shutil.rmtree(out)
shutil.copytree('site',out)
for row in Path('SHA256SUMS').read_text().splitlines():
    sha,name=row.split()
    if name.endswith('Direct.zip'):
        assert hashlib.sha256(Path(name).read_bytes()).hexdigest()==sha
        break
else: raise RuntimeError('No verified installer')
parts=[]
with zipfile.ZipFile(name) as archive:
    for offset,file in [(0,'boot.bin'),(0x8000,'table.bin'),(0xe000,'boot_app0.bin'),(0x10000,'app.bin'),(0x1a0000,'empty.bin')]:
        data=Path('firmware/prebuilt/boot_app0.bin').read_bytes() if offset==0xe000 else archive.read('data/'+file)
        assert offset+len(data)<=4194304
        if parts: assert end<=offset
        end=offset+len(data)
        (out/file).write_bytes(data)
        parts.append(dict(path=file,offset=offset))
assert (out/'table.bin').read_bytes()==Path('layouts/STORAGE.bin').read_bytes()
assert (out/'app.bin').read_bytes()==Path('firmware/prebuilt/esp32_hid.ino.bin').read_bytes()
manifest=dict(name='Legacy recovery · Pult 4.0 STORAGE',version='4.0',builds=[dict(chipFamily='ESP32-S3',parts=parts)])
(out/'legacy.json').write_text(json.dumps(manifest,indent=2))
shutil.make_archive('dist/Pult-Web-6','zip',out)
with zipfile.ZipFile('dist/Pult-Web-6.zip','a') as z:
    for name in ['START-WEB.bat','Start-Web.ps1']:
        z.writestr(name,(Path('ci')/name).read_text().replace('\n','\r\n'))
