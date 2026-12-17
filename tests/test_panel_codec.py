import json
from pathlib import Path
import sys
import unittest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'companion'))
from pult_native_panel import decode, packet, rows


class Panels(unittest.TestCase):
    def test_examples(self):
        data = decode((ROOT / 'panels/studio.json').read_bytes())
        self.assertEqual(list(map(len, rows(data['buttons']))), [2, 1, 2])
        self.assertEqual(packet(data['buttons'][0]).hex(), '0603011600000000')
        self.assertEqual(packet(data['buttons'][2]).hex(), '0606cd0000000000')
        v1 = decode(b'{"name":"Old","buttons":[{"label":"a","code":4,"mod":0}]}')
        self.assertEqual(packet(v1['buttons'][0]).hex(), '0603000400000000')

    def test_bad_input(self):
        data = decode((ROOT / 'panels/studio.json').read_bytes())
        for change in (dict(code=True), dict(mod=1), dict(code=4), dict(wide=0),
                       dict(type='shell'), dict(command='x'), dict(label='\n')):
            value = dict(data, buttons=[dict(data['buttons'][2], **change)])
            with self.assertRaises(ValueError):
                decode(json.dumps(value).encode())
        for raw in (b' '*4097, b'['*2000, b'null', b'\xff', b'{"version":3}'):
            with self.assertRaises(ValueError):
                decode(raw)


if __name__ == '__main__':
    unittest.main()
