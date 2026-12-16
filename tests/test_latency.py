import sys
import unittest
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "companion"))
from pult_latency import Sample, summary

class ProbeTests(unittest.TestCase):
    def test_event_before_ack(self):
        s = Sample(1000000)
        s.event(2500000)
        self.assertIsNone(s.result())
        s.ack(3000000)
        self.assertEqual(s.result(), 1.5)
        s.event(9000000)
        self.assertEqual(s.result(), 1.5)

    def test_event_after_ack(self):
        s = Sample(1000000)
        s.ack(2000000)
        s.event(3000000)
        self.assertEqual(s.result(), 2.0)

    def test_invalidation(self):
        s = Sample(1000000)
        s.event(0)
        s.ack(2000000)
        self.assertIsNone(s.result())
        s.event(3000000)
        s.invalid = True
        self.assertIsNone(s.result())

    def test_statistics(self):
        self.assertIsNone(summary([]))
        self.assertEqual(summary([4,1,3,2]), (4,2.5,4,4))

if __name__ == "__main__":
    unittest.main()
