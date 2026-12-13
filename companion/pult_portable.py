"""Run an explicitly selected Pult Portable board as a mouse and slide remote."""

import argparse
import re
import time

ACTIONS = {"move", "scroll", "left", "right", "next", "previous", "escape"}


def parse_action(line):
    match = re.fullmatch(r"PULT_INPUT ([a-z]+) (-?[0-9]{1,3}) (-?[0-9]{1,3})", line)
    if not match:
        return None
    action, first, second = match.groups()
    x, y = int(first), int(second)
    if action not in ACTIONS or not all(-127 <= v <= 127 for v in (x, y)):
        return None
    if action == "scroll" and y != 0:
        return None
    if action not in {"move", "scroll"} and (x != 0 or y != 0):
        return None
    return action, x, y


def run(port_name):
    from pynput import keyboard, mouse
    import serial

    pointer = mouse.Controller()
    keys = keyboard.Controller()
    nav = {"next": keyboard.Key.right, "previous": keyboard.Key.left, "escape": keyboard.Key.esc}
    print("Press Ctrl+C here to stop accepting input.")
    with serial.Serial(port_name, 115200, timeout=0.1, write_timeout=1) as port:
        time.sleep(1.0)
        port.reset_input_buffer()
        port.write(b"HELLO\n")
        configured = False
        next_ping = 0.0
        setup_deadline = time.monotonic() + 8
        pending = bytearray()
        while True:
            now = time.monotonic()
            if now >= next_ping:
                if configured:
                    port.write(b"PING\n")
                elif now < setup_deadline:
                    port.write(b"HELLO\n")
                else:
                    raise RuntimeError("The selected port did not identify itself as Pult Portable.")
                next_ping = now + 0.8
            pending.extend(port.read(port.in_waiting or 1))
            while b"\n" in pending:
                raw, _, tail = pending.partition(b"\n")
                pending = bytearray(tail)
                line = raw.decode("ascii", "ignore").rstrip("\r")
                if not configured and line.startswith("PULT_SETUP ") and len(line) < 200:
                    print(line.removeprefix("PULT_SETUP "))
                    configured = True
                    continue
                request = parse_action(line) if configured else None
                if request is None:
                    continue
                action, x, y = request
                if action == "move":
                    pointer.move(x, y)
                elif action == "scroll":
                    pointer.scroll(0, x)
                elif action in {"left", "right"}:
                    pointer.click(mouse.Button.left if action == "left" else mouse.Button.right)
                else:
                    keys.tap(nav[action])
            if len(pending) > 1024:
                pending.clear()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("port", help="Board serial port, e.g. COM5 or /dev/ttyUSB0")
    args = parser.parse_args()
    try:
        run(args.port)
    except KeyboardInterrupt:
        print("\nPult Portable stopped.")
    except (ImportError, OSError, RuntimeError) as error:
        parser.exit(1, f"{error}\n")


if __name__ == "__main__":
    main()
