"""Validate the default Native 6 launcher and stage the same manifest for CI."""
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

NS = "http://schemas.android.com/apk/res/android"
A = "{" + NS + "}"
ET.register_namespace("android", NS)
root = ET.parse("apk/AndroidManifest.xml")
app = root.getroot().find("application")
old = next(a for a in app.findall("activity") if a.get(A+"name")==".MainActivity")
new = next(a for a in app.findall("activity") if a.get(A+"name")==".NativeV6Activity")
assert old.get(A+"exported")=="false" and new.get(A+"exported")=="true"
assert [a for a in app.findall("activity") if any(
    c.get(A+"name")=="android.intent.category.LAUNCHER"
    for c in a.findall("intent-filter/category"))]==[new]
root.write(Path(sys.argv[1]), encoding="utf-8", xml_declaration=True)
