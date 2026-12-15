"""Share a selected desktop monitor on a private network until Ctrl+C."""
import argparse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import io
import ipaddress
import secrets
import threading
import time

PRIVATE = tuple(ipaddress.ip_network(network) for network in
                ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "127.0.0.0/8"))


def private_address(value):
    address = ipaddress.IPv4Address(value)
    if not any(address in network for network in PRIVATE):
        raise ValueError("Choose a private IPv4 address assigned to this computer.")
    return str(address)


class Frames:
    def __init__(self):
        self.condition = threading.Condition()
        self.frame = None
        self.sequence = 0
        self.closed = False

    def publish(self, jpeg):
        with self.condition:
            self.frame = jpeg
            self.sequence += 1
            self.condition.notify_all()

    def next(self, previous):
        with self.condition:
            self.condition.wait_for(lambda: self.closed or self.sequence != previous, 3)
            return self.sequence, None if self.closed or self.sequence == previous else self.frame

    def close(self):
        with self.condition:
            self.closed = True
            self.frame = None
            self.condition.notify_all()


class ViewerServer(ThreadingHTTPServer):
    daemon_threads = True

    def __init__(self, address, frames, token):
        self.frames = frames
        self.token = token
        self.slots = threading.BoundedSemaphore(4)
        super().__init__(address, ViewerHandler)

    def get_request(self):
        connection, address = super().get_request()
        connection.settimeout(4)
        return connection, address

    def process_request(self, request, address):
        if not self.slots.acquire(blocking=False):
            self.shutdown_request(request)
            return
        try:
            super().process_request(request, address)
        except Exception:
            self.slots.release()
            raise

    def process_request_thread(self, request, address):
        try:
            super().process_request_thread(request, address)
        finally:
            self.slots.release()


class ViewerHandler(BaseHTTPRequestHandler):
    def log_message(self, *_):
        # The capability URL is a secret; do not log it.
        pass

    def send_viewer_headers(self, content_type):
        self.send_response(200)
        self.send_header("Content-Type", content_type)
        self.send_header("Cache-Control", "no-store")
        self.send_header("Referrer-Policy", "no-referrer")
        self.send_header("X-Frame-Options", "DENY")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Content-Security-Policy", "default-src 'none'; img-src 'self'; style-src 'unsafe-inline'")
        self.end_headers()

    def do_GET(self):
        root = "/" + self.server.token
        if secrets.compare_digest(self.path.encode(), root.encode()):
            self.send_viewer_headers("text/html; charset=utf-8")
            self.wfile.write(("<!doctype html><meta name=viewport content='width=device-width'>"
                              "<title>Pult Desktop Live</title><style>body{margin:0;background:#111}"
                              "img{width:100%;height:100vh;object-fit:contain}</style>"
                              "<img alt='Desktop live stream' src='" + root + "/live'>").encode())
            return
        if secrets.compare_digest(self.path.encode(), (root + "/snapshot").encode()):
            with self.server.frames.condition:
                frame = self.server.frames.frame
            if frame is None:
                self.send_error(503)
                return
            self.send_viewer_headers("image/jpeg")
            self.wfile.write(frame)
            return
        if not secrets.compare_digest(self.path.encode(), (root + "/live").encode()):
            self.send_error(404)
            return
        self.send_viewer_headers("multipart/x-mixed-replace; boundary=pultframe")
        sequence = 0
        frames = self.server.frames
        try:
            while not frames.closed:
                sequence, frame = frames.next(sequence)
                if frame is None:
                    continue
                self.wfile.write(b"--pultframe\r\nContent-Type: image/jpeg\r\nContent-Length: " +
                                 str(len(frame)).encode() + b"\r\n\r\n" + frame + b"\r\n")
                self.wfile.flush()
        except (BrokenPipeError, ConnectionResetError, TimeoutError):
            return


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--bind", type=private_address, required=True,
                        help="Explicit private LAN address of the computer")
    parser.add_argument("--port", type=int, default=8769)
    parser.add_argument("--monitor", type=int, default=1)
    parser.add_argument("--fps", type=int, choices=range(1, 16), default=8)
    args = parser.parse_args()
    from mss import mss
    from PIL import Image

    if not 1024 <= args.port <= 65535:
        parser.error("Choose a port from 1024 to 65535.")
    print("The selected monitor will be visible to anyone with the secret local URL.")
    print("Do not share confidential content. Press Ctrl+C to stop.")
    if input("Type SHARE to start: ") != "SHARE":
        return

    frames = Frames()
    token = secrets.token_urlsafe(24)
    with mss() as capture:
        if not 1 <= args.monitor < len(capture.monitors):
            parser.error("Monitor does not exist. Choose a physical monitor number.")
        with ViewerServer((args.bind, args.port), frames, token) as server:
            thread = threading.Thread(target=server.serve_forever, daemon=True)
            thread.start()
            print(f"Open on phone: http://{args.bind}:{args.port}/{token}")
            try:
                while True:
                    started = time.monotonic()
                    shot = capture.grab(capture.monitors[args.monitor])
                    image = Image.frombytes("RGB", shot.size, shot.rgb)
                    image.thumbnail((1280, 720))
                    with io.BytesIO() as data:
                        image.save(data, format="JPEG", quality=70)
                        frames.publish(data.getvalue())
                    time.sleep(max(0, 1 / args.fps - (time.monotonic() - started)))
            except KeyboardInterrupt:
                print("\nScreen sharing stopped.")
            finally:
                frames.close()
                server.shutdown()
                thread.join()


if __name__ == "__main__":
    main()
