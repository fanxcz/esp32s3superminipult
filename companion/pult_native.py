"""Pult 6 native protocol client. Python 3.10+, no third-party packages."""
import argparse
import base64
import getpass
import http.client
import json
import re
import sys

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


def neutral():
    return frame(4, 0, 0, 0, 0, 0, 0)


def click(buttons):
    return frame(5, bounded(buttons, 1, 31), 0, 0, 0, 0, 0)


class NativeClient:
    def __init__(self, pin, factory=http.client.HTTPConnection):
        if not re.fullmatch(r"[0-9a-f]{32}", pin):
            raise ValueError("expected 32 lowercase hex characters from physical UART")
        self._auth = "Basic " + base64.b64encode(("pult:" + pin).encode("ascii")).decode("ascii")
        self._factory = factory

    def _exchange(self, packet=None):
        connection = self._factory(HOST, 80, timeout=1.5)
        headers = {"Authorization": self._auth, "X-Pult-Client": "native-v6", "Connection": "close"}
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
            if response.status != 200:
                raise OSError(f"Pult HTTP {response.status}")
            return body
        finally:
            connection.close()

    def status(self):
        data = json.loads(self._exchange())
        if data.get("protocol") != 6:
            raise ValueError("wrong firmware protocol")
        return data

    def send(self, packet):
        if self._exchange(packet) != b"ok":
            raise ValueError("unexpected acknowledgement")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["status", "release", "gui"], default="gui", nargs="?")
    args = parser.parse_args()
    if args.command == "gui":
        from pult_native_ui import run
        run()
        return
    client = NativeClient(getpass.getpass("Pult UART PIN: "))
    if args.command == "status":
        print(json.dumps(client.status(), indent=2))
    else:
        client.send(neutral())
        print("Released")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError) as error:
        sys.exit(str(error))
