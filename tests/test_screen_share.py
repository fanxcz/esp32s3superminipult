import http.client
from pathlib import Path
import sys
import threading
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "companion"))
from screen_share import Frames, ViewerServer, private_address


class ScreenShareTest(unittest.TestCase):
    def test_bind(self):
        self.assertEqual(private_address("192.168.4.2"), "192.168.4.2")
        for value in ("0.0.0.0", "8.8.8.8", "169.254.1.1"):
            with self.assertRaises(ValueError):
                private_address(value)

    def test_token(self):
        frames = Frames()
        frames.publish(b"test-jpeg")
        server = ViewerServer(("127.0.0.1", 0), frames, "test-secret")
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            for path, code in (("/", 404), ("/wrong/live", 404), ("/test-secret", 200), ("/test-secret/snapshot", 200), ("/wrong/snapshot",404)):
                connection = http.client.HTTPConnection("127.0.0.1", server.server_port, timeout=2)
                connection.request("GET", path)
                response = connection.getresponse()
                self.assertEqual(response.status, code)
                response.read()
                connection.close()
        finally:
            frames.close()
            server.shutdown()
            server.server_close()
            thread.join()

    def test_frames(self):
        frames = Frames()
        frames.publish(b"first")
        frames.publish(b"second")
        self.assertEqual(frames.next(0), (2, b"second"))
        frames.close()
        self.assertEqual(frames.next(2), (2, None))


if __name__ == "__main__":
    unittest.main()
