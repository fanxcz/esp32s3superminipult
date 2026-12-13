"""Exercise the companion's input validation without opening a desktop."""

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "companion"))
from pult_portable import parse_action


class PortableProtocolTest(unittest.TestCase):
    def test_allowed(self):
        self.assertEqual(parse_action("PULT_INPUT move -127 127"), ("move", -127, 127))
        self.assertEqual(parse_action("PULT_INPUT next 0 0"), ("next", 0, 0))

    def test_rejected(self):
        for line in ("PULT_INPUT move -128 0", "PULT_INPUT scroll 1 1",
                     "PULT_INPUT next 1 0", "PULT_INPUT shutdown 0 0",
                     "PULT_INPUT left 0 0 extra", "debug message"):
            self.assertIsNone(parse_action(line))


if __name__ == "__main__":
    unittest.main()
