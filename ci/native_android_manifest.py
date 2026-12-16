"""Generate a distinct v6 development manifest; preserve the legacy source manifest."""
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

NS = "http://schemas.android.com/apk/res/android"
A = "{" + NS + "}"
ET.register_namespace("android", NS)
root = ET.parse("apk/AndroidManifest.xml")
root.getroot().set(A + "versionCode", "61")
root.getroot().set(A + "versionName", "6.0.0-dev.2")
app = root.getroot().find("application")
old = next(a for a in app.findall("activity") if a.get(A+"name")==".MainActivity")
new = next(a for a in app.findall("activity") if a.get(A+"name")==".NativeV6Activity")
for intent in old.findall("intent-filter"):
    if any(c.get(A+"name")=="android.intent.category.LAUNCHER" for c in intent.findall("category")):
        old.remove(intent)
        new.append(intent)
new.set(A+"exported", "true")
root.write(Path(sys.argv[1]), encoding="utf-8", xml_declaration=True)

