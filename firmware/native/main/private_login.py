"""Generate credentials once per private Storage build directory."""
from pathlib import Path
import re
import secrets
import sys


def generate(login, header):
    if not login.exists():
        with login.open("x", encoding="ascii") as output:
            output.write(f"Wi-Fi: {secrets.token_hex(8)}\nLogin: pult\nPIN: {secrets.token_hex(16)}\n")
    match = re.fullmatch(r"Wi-Fi: ([ -~]{8,63})\nLogin: pult\nPIN: ([0-9a-f]{32})\n?",
                         login.read_text(encoding="ascii"))
    if not match:
        raise ValueError("Invalid private-login.txt; refusing to replace existing credentials")
    password, pin = match.groups()
    # Encode bytes, never interpolate a user password as C source.
    literal = "".join(f"\\x{ord(c):02x}" for c in password)
    content = f'#define PRIVATE_WIFI "{literal}"\n#define PRIVATE_PIN "{pin}"\n'
    if not header.exists() or header.read_text(encoding="ascii") != content:
        header.write_text(content, encoding="ascii")


if __name__ == "__main__":
    generate(Path(sys.argv[1]), Path(sys.argv[2]))
