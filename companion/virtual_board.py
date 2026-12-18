"""Local Pult Native v6 packet recorder. No operating-system HID backend."""
import argparse
import collections
import hmac
import ipaddress
import json
import secrets
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from pult_native import mouse, game, key, neutral, click, media


def valid(frame):
    if len(frame) != 8 or frame[0] != 6:
        return False
    _, op, a, b, c, d, e, f = frame
    def axis(v):
        return v if v < 128 else v-256
    try:
        if op == 1:
            return frame == mouse(a, axis(b), axis(c), axis(d), axis(e))
        if op == 2:
            return frame == game(axis(a), axis(b), axis(c), axis(d), e+256*f)
        if op == 3:
            return frame == key(a, b)
        if op == 4:
            return frame == neutral()
        if op == 5:
            return frame == click(a)
        if op == 6:
            return frame == media(a)
    except ValueError:
        pass
    return False


class Board:
    def __init__(self):
        self.frames = collections.deque(maxlen=64)
        self.lock = threading.Lock()
        self.x = self.y = self.count = self.expiry = 0
        self.held = None

    def accept(self, data):
        if not valid(data):
            return False
        with self.lock:
            self.frames.append(data.hex())
            self.count += 1
            if data[1] == 1:
                self.x += int.from_bytes(data[3:4], 'little', signed=True)
                self.y += int.from_bytes(data[4:5], 'little', signed=True)
            if data[1] in (1, 2, 4):
                self.expiry = time.monotonic() + 0.7
                self.held = data.hex() if data[1] != 4 else None
        return True

    def snapshot(self):
        with self.lock:
            return dict(version='SIM', protocol=6, usb=True, simulated=True,
                        accepted=self.count, x=self.x, y=self.y,
                        held=self.held if time.monotonic() < self.expiry else None)

    def export(self):
        with self.lock:
            return json.dumps(list(self.frames)).encode()


class Handler(BaseHTTPRequestHandler):
    def setup(self):
        super().setup()
        self.connection.settimeout(3)

    def reply(self, status, data=b'', mime='text/plain'):
        self.send_response(status)
        self.send_header('Content-Type', mime)
        self.send_header('Cache-Control', 'no-store')
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def authorized(self):
        field = self.headers.get('X-Pult-Simulation', '').encode('latin1')
        return hmac.compare_digest(self.server.token.encode(), field)

    def do_GET(self):
        if not self.authorized():
            return self.reply(403)
        if self.path == '/status':
            return self.reply(200, json.dumps(self.server.board.snapshot()).encode(), 'application/json')
        if self.path == '/trace':
            return self.reply(200, self.server.board.export(), 'application/json')
        self.reply(404)

    def do_POST(self):
        if not self.authorized():
            return self.reply(403)
        if self.path != '/input':
            return self.reply(404)
        if self.headers.get('Transfer-Encoding') or self.headers.get_all('Content-Length') != ['8']:
            return self.reply(400)
        frame = self.rfile.read(8)
        if not self.server.board.accept(frame):
            return self.reply(400)
        self.reply(200, b'ok')

    def log_message(self, *args):
        pass


def server(host, port):
    ip = ipaddress.IPv4Address(host)
    nets = ('10.0.0.0/8','192.168.0.0/16','172.16.0.0/12','127.0.0.0/8')
    if not any(ip in ipaddress.ip_network(v) for v in nets):
        raise ValueError('Specify a private IPv4 address or localhost')
    srv = ThreadingHTTPServer((host, port), Handler)
    srv.token = secrets.token_hex(8)
    srv.board = Board()
    return srv


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--bind', default='127.0.0.1', help='Local private IPv4 on trusted Wi-Fi')
    args = parser.parse_args()
    with server(args.bind, 8765) as srv:
        print(f'Virtual S3   {args.bind}:8765   session {srv.token}', flush=True)
        print('Ctrl+C to save up to 64 frames. Use only on a trusted network.')
        try:
            srv.serve_forever()
        except KeyboardInterrupt:
            if srv.board.snapshot()['accepted']:
                path = Path(f'pult-{time.time_ns()}.json')
                path.write_bytes(srv.board.export())
                print(path.resolve())


if __name__ == '__main__':
    main()
