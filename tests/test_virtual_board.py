import http.client
import json
from pathlib import Path
import sys
import threading
import unittest
from unittest.mock import patch
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'companion'))
import virtual_board as v


class Recorder(unittest.TestCase):
    def test_packets(self):
        b=v.Board()
        for bad in (b'',bytes(8),bytes([6,1,1,128,0,0,0,0]),bytes([6,3,0,4,0,0,0,1])):
            self.assertFalse(b.accept(bad))
        for frame in (v.key(0,4),v.game(1,2,-3,4,65535),v.neutral(),v.media(205),v.click(2)):
            self.assertTrue(b.accept(frame))
        with patch('virtual_board.time.monotonic',side_effect=[1,1.6,1.8]):
            b.accept(v.mouse(1,-20,43))
            self.assertTrue(b.snapshot()['held'])
            self.assertIsNone(b.snapshot()['held'])
        self.assertEqual((b.x,b.y),(-20,43))
        for _ in range(90):
            b.accept(v.neutral())
        self.assertEqual(len(json.loads(b.export())),64)

    def test_http(self):
        with self.assertRaises(ValueError):
            v.server('0.0.0.0',0)
        with v.server('127.0.0.1',0) as srv:
            thread=threading.Thread(target=srv.serve_forever,daemon=True)
            thread.start()
            def call(path,body=None,token=srv.token):
                c=http.client.HTTPConnection(*srv.server_address,timeout=2)
                try:
                    c.request('GET' if body is None else 'POST',path,body,{'X-Pult-Simulation':token})
                    r=c.getresponse()
                    return r.status,r.read()
                finally:
                    c.close()
            try:
                self.assertEqual(call('/status',token='bad')[0],403)
                self.assertTrue(json.loads(call('/status')[1])['simulated'])
                self.assertEqual(call('/input',b'abc')[0],400)
                self.assertEqual(call('/input',v.key(0,4)),(200,b'ok'))
                self.assertEqual(json.loads(call('/trace')[1]),['0603000400000000'])
                self.assertEqual(call('/ota',v.neutral())[0],404)
            finally:
                srv.shutdown()
                thread.join()


if __name__=='__main__':
    unittest.main()
