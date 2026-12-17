"""Pult 6 native protocol client. Python 3.10+, no third-party packages."""
import argparse
import base64
import getpass
import hashlib
from pathlib import Path
import http.client
import json
import re
import sys
import time

HOST = "192.168.4.1"


def bounded(value, low, high):
    if not isinstance(value, int) or not low <= value <= high:
        raise ValueError(f"value must be {low}..{high}")
    return value


def axis(value):
    return bounded(value, -127, 127) & 255


def frame(op, *fields):
    if len(fields) != 6:
        raise ValueError("expected six payload bytes")
    return bytes([6, op, *fields])


def mouse(buttons, x, y, wheel=0, pan=0):
    return frame(1, bounded(buttons, 0, 31), axis(x), axis(y), axis(wheel), axis(pan), 0)


def game(x, y, rx, ry, buttons):
    bounded(buttons, 0, 65535)
    return frame(2, axis(x), axis(y), axis(rx), axis(ry), buttons & 255, buttons >> 8)


def key(modifiers, usage):
    return frame(3, bounded(modifiers, 0, 255), bounded(usage, 4, 115), 0, 0, 0, 0)


def media(usage):
    if usage not in (111,112,181,182,183,205,226,233,234):
        raise ValueError("Unsupported consumer control")
    return frame(6,usage,0,0,0,0,0)


def neutral():
    return frame(4, 0, 0, 0, 0, 0, 0)


def click(buttons):
    return frame(5, bounded(buttons, 1, 31), 0, 0, 0, 0, 0)


class BusyError(OSError):
    """Explicit server rejection: safe to retry; ambiguous network errors are not."""


class NativeClient:
    def __init__(self, pin, factory=http.client.HTTPConnection, persistent=False):
        if pin != "" and not re.fullmatch(r"[0-9a-f]{32}", pin):
            raise ValueError("expected 32 lowercase hex characters from physical UART")
        self._auth = "Basic " + base64.b64encode(("pult:" + pin).encode("ascii")).decode("ascii") if pin else None
        self._factory = factory
        self._persistent = persistent
        self._connection = None

    def close(self):
        if self._connection is not None:
            self._connection.close()
            self._connection = None

    def _exchange(self, packet=None):
        connection = self._connection or self._factory(HOST, 80, timeout=1.5)
        if self._persistent:
            self._connection = connection
        headers = {"X-Pult-Client": "native-v6",
                   "Connection": "keep-alive" if self._persistent else "close"}
        if self._auth:
            headers["Authorization"] = self._auth
        try:
            if packet is None:
                connection.request("GET", "/status", headers=headers)
            else:
                if not isinstance(packet, bytes) or len(packet) != 8 or packet[0] != 6:
                    raise ValueError("invalid native packet")
                headers["Content-Type"] = "application/octet-stream"
                connection.request("POST", "/input", body=packet, headers=headers)
            response = connection.getresponse()
            body = response.read(1025)
            if len(body) > 1024:
                raise ValueError("oversize response")
            if response.status == 503 and packet is not None:
                raise BusyError("Pult HID busy")
            if response.status != 200:
                raise OSError(f"Pult HTTP {response.status}")
            return body
        except BusyError:
            raise
        except Exception:
            self.close()
            raise
        finally:
            if not self._persistent:
                connection.close()

    def ota_command(self, command, image=None, digest=None):
        if not self._auth:
            raise ValueError("OTA requires a PIN")
        if command not in ("stage", "activate", "abort", "confirm"):
            raise ValueError("invalid OTA command")
        if command == "stage":
            if not isinstance(image, bytes) or len(image) < 24 or len(image) > 0x1e0000:
                raise ValueError("invalid OTA image size")
            if image[0] != 0xe9 or int.from_bytes(image[12:14], "little") != 9:
                raise ValueError("expected ESP32-S3 application image")
            if not isinstance(digest, str) or not re.fullmatch(r"[0-9a-f]{64}", digest):
                raise ValueError("expected independently verified SHA256")
            if hashlib.sha256(image).hexdigest() != digest:
                raise ValueError("image digest mismatch")
            status = self.status()
            if status.get("ota_pending_verify") or len(image) > status.get("ota_capacity", 0):
                raise ValueError("OTA not ready or image too large")
        else:
            if image is not None or digest is not None:
                raise ValueError("unexpected OTA image")
            image = b""
        connection = self._factory(HOST, 80, timeout=30)
        headers = {"Authorization": self._auth, "X-Pult-Client": "native-v6",
                   "Connection": "close", "Content-Type": "application/octet-stream"}
        if command == "stage":
            headers["X-Pult-SHA256"] = digest
        path = "/ota" if command == "stage" else "/ota/" + command
        try:
            connection.request("POST", path, body=image, headers=headers)
            response = connection.getresponse()
            body = response.read(1025)
            if response.status != 200 or len(body) > 1024:
                raise OSError(f"OTA HTTP {response.status}")
        finally:
            connection.close()

    def status(self):
        data = json.loads(self._exchange())
        if data.get("protocol") != 6:
            raise ValueError("wrong firmware protocol")
        return data

    def send(self, packet):
        for attempt in range(8):
            try:
                if self._exchange(packet) != b"ok":
                    raise ValueError("unexpected acknowledgement")
                return
            except BusyError:
                if attempt == 7:
                    raise
                time.sleep(.005)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["status", "release", "gui", "ota-stage", "ota-activate", "ota-abort", "ota-confirm"], default="gui", nargs="?")
    parser.add_argument("--image", type=Path)
    parser.add_argument("--sha256")
    parser.add_argument("--confirm", action="store_true", help="Explicitly authorize activation or boot confirmation")
    args = parser.parse_args()
    if args.command == "gui":
        from pult_native_ui import run
        run()
        return
    client = NativeClient(getpass.getpass("Pult UART PIN: "))
    if args.command == "status":
        print(json.dumps(client.status(), indent=2))
    elif args.command.startswith("ota-"):
        command = args.command[4:]
        if command in ("activate", "confirm") and not args.confirm:
            parser.error("Use --confirm only after reviewing the image or testing the running firmware")
        if command == "stage":
            if not args.image or not args.sha256:
                parser.error("--image and independently verified --sha256 are required")
            with args.image.open("rb") as stream:
                image = stream.read(0x1e0001)
            client.ota_command(command, image, args.sha256)
        else:
            client.ota_command(command)
        print("OTA", command, "accepted; no remote reboot")
    else:
        client.send(neutral())
        print("Released")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError) as error:
        sys.exit(str(error))
