"""Generate reproducible compressed UI and exact inline-resource CSP."""
import base64
import gzip
import hashlib
from pathlib import Path
import re
import sys

def build(source, target):
    # HTML parsers normalize line endings before hashing inline scripts/styles.
    # Embed the same bytes on Windows and Linux so the browser accepts the CSP.
    raw = Path(source).read_bytes().replace(b"\r\n", b"\n").replace(b"\r", b"\n")
    def digest(tag):
        parts = re.findall(rb"<"+tag+rb">([\s\S]*?)</"+tag+rb">", raw)
        if len(parts) != 1:
            raise ValueError(f"expected exactly one {tag!r}")
        return "'sha256-" + base64.b64encode(hashlib.sha256(parts[0]).digest()).decode() + "'"
    csp = ("default-src 'none'; script-src " + digest(b"script") +
           "; style-src " + digest(b"style") +
           "; img-src 'self'; connect-src 'self' ws://192.168.4.1; base-uri 'none'; frame-ancestors 'none'; form-action 'none'")
    compressed = gzip.compress(raw, compresslevel=9, mtime=0)
    lines = [','.join(str(x) for x in compressed[i:i+24])+',' for i in range(0,len(compressed),24)]
    Path(target).write_text('#pragma once\n#define PULT_PAGE_CSP "'+csp+'"\nstatic const unsigned char pult_page_gzip[] = {\n'+'\n'.join(lines)+'\n};\n', encoding='ascii')
    print(f"Pult web UI: {len(raw)} -> {len(compressed)} bytes")

if __name__ == "__main__":
    build(*sys.argv[1:])
