"""Run with xvfb-run on Linux. No actual device connections."""
from pathlib import Path
import sys
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'companion'))
import pult_native_ui as ui


class DesktopPanel(unittest.TestCase):
    def test_preview_then_offer(self):
        with patch.object(ui.Remote, 'connect'), patch.object(ui.Remote, 'worker'):
            app = ui.Remote()
            self.addCleanup(app.destroy)
            app.last = (25,25)
            app.dx = 30
            app.buttons = 1
            app.clear()
            self.assertIsNone(app.last)
            self.assertEqual((app.dx, app.dy, app.buttons), (0,0,0))
            with patch.object(ui.filedialog, 'askopenfilename', return_value=ROOT / 'panels/studio.json'):
                app.open_panel()
            app.book.select(app.book.tabs()[-1])
            app.update_idletasks()
            button = app.panel_keys.winfo_children()[1].winfo_children()[0]
            with patch.object(app, 'offer') as offer:
                button.invoke()
                offer.assert_not_called()
                self.assertIn('06 06 cd', app.panel_note.get())
                app.preview.set(False)
                app.ready = True
                button.invoke()
                offer.assert_called_once_with(bytes.fromhex('0606cd0000000000'))
                bar = app.panel_keys.master.winfo_children()[0]
                demo = next(b for b in bar.winfo_children() if b.cget('text') == 'Studio + Media')
                demo.invoke()
                self.assertTrue(app.preview.get())
                app.panel_keys.winfo_children()[0].winfo_children()[0].invoke()
                self.assertEqual(app.panel_note.get(), 'V6 · 06 03 01 16 00 00 00 00')
                self.assertEqual(offer.call_count, 1)


if __name__ == '__main__':
    unittest.main()
