import sys
import hashlib
import unittest
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"companion"))
from pult_native import NativeClient, mouse, game, key, click, neutral

class Response:
    status=200
    def __init__(self,body):self.body=body
    def read(self,n):return self.body[:n]

class Connection:
    def __init__(self,host,port,timeout):
        assert (host,port)==("192.168.4.1",80)
        self.request_args=None
        self.closed=False
    def request(self,method,path,body=None,headers=None):
        self.request_args=(method,path,body,headers)
    def getresponse(self):
        return Response(b'{"protocol":6,"usb":true,"ota_capacity":1966080}' if self.request_args[0]=="GET" else b"ok")
    def close(self):self.closed=True

class NativeTests(unittest.TestCase):
    def test_vectors(self):
        self.assertEqual(mouse(0,-127,127),bytes.fromhex("060100817f000000"))
        self.assertEqual(game(-127,127,0,1,0x1234),bytes.fromhex("0602817f00013412"))
        self.assertEqual(key(2,4),bytes.fromhex("0603020400000000"))
        self.assertEqual(neutral(),bytes.fromhex("0604000000000000"))
        self.assertEqual(click(1),bytes.fromhex("0605010000000000"))
        with self.assertRaises(ValueError):mouse(0,-128,0)
        with self.assertRaises(ValueError):game(0,0,0,0,65536)
    def test_client(self):
        objects=[]
        def factory(*args,**kwargs):
            item=Connection(*args,**kwargs);objects.append(item);return item
        client=NativeClient("a"*32,factory)
        self.assertTrue(client.status()["usb"])
        client.send(neutral())
        method,path,body,headers=objects[-1].request_args
        self.assertEqual((method,path,body),("POST","/input",neutral()))
        self.assertEqual(headers["X-Pult-Client"],"native-v6")
        self.assertTrue(headers["Authorization"].startswith("Basic "))
        self.assertTrue(all(c.closed for c in objects))
        with self.assertRaises(ValueError):client.send(b"bad")
    def test_busy_retries_and_persistence(self):
        class BusyConnection(Connection):
            def __init__(self,*args,**kwargs):
                super().__init__(*args,**kwargs);self.calls=0
            def getresponse(self):
                self.calls+=1
                response=Response(b"ok")
                response.status=503 if self.calls==1 else 200
                return response
        objects=[]
        def factory(*args,**kwargs):
            item=BusyConnection(*args,**kwargs);objects.append(item);return item
        client=NativeClient("a"*32,factory,persistent=True)
        client.send(click(1));client.send(key(0,4))
        self.assertEqual(len(objects),1)
        self.assertEqual(objects[0].calls,3)
        client.close();self.assertTrue(objects[0].closed)
    def test_no_retry_after_disconnect(self):
        class Broken(Connection):
            def getresponse(self):raise ConnectionResetError("ambiguous response")
        calls=[]
        def factory(*args,**kwargs):
            calls.append(1);return Broken(*args,**kwargs)
        with self.assertRaises(ConnectionResetError):NativeClient("a"*32,factory).send(click(1))
        self.assertEqual(len(calls),1)
    def test_ota(self):
        connections=[]
        def factory(*args,**kwargs):
            item=Connection(*args,**kwargs);connections.append(item);return item
        client=NativeClient("a"*32,factory)
        raw=bytearray(24);raw[0]=0xe9;raw[12]=9
        image=bytes(raw)
        digest=hashlib.sha256(image).hexdigest()
        with self.assertRaises(ValueError):client.ota_command("stage",image,"0"*64)
        self.assertFalse(connections)
        client.ota_command("stage",image,digest)
        self.assertEqual(connections[-1].request_args[:3],("POST","/ota",image))
        self.assertEqual(connections[-1].request_args[3]["X-Pult-SHA256"],digest)
        client.ota_command("activate")
        self.assertEqual(connections[-1].request_args[:3],("POST","/ota/activate",b""))
        self.assertTrue(all(c.closed for c in connections))
    def test_pin(self):
        with self.assertRaises(ValueError):NativeClient("invalid")

if __name__=="__main__":unittest.main()
