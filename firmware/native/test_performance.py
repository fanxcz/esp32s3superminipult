"""Static regression guards; actual USB/Wi-Fi timing requires a board."""
import csv
from pathlib import Path
import re
import unittest

ROOT=Path(__file__).parent

class Performance(unittest.TestCase):
    def test_storage_layout(self):
        rows={}
        with (ROOT/"partitions-storage.csv").open() as source:
            for r in csv.reader(line for line in source if not line.startswith("#")):
                rows[r[0]]=(int(r[3],0),int(r[4],0))
        values=sorted(rows.values())
        self.assertEqual(rows["factory"],(0x10000,0x160000))
        self.assertEqual(rows["nppfat"],(0x170000,0x280000))
        self.assertGreaterEqual(rows["nppfat"][1],2*1024*1024)
        self.assertTrue(all(a+n<=b for (a,n),(b,_) in zip(values,values[1:])))
        self.assertLessEqual(max(a+n for a,n in values),4*1024*1024)
    def test_psram_explicit(self):
        config=(ROOT/"sdkconfig.defaults").read_text()
        self.assertIn("CONFIG_SPIRAM_USE_CAPS_ALLOC=y",config)
        code=(ROOT/"main/ram_routes.c").read_text()
        self.assertIn("heap_caps_malloc(available,MALLOC_CAP_SPIRAM|MALLOC_CAP_8BIT)",code)
    def test_nonblocking_pulse(self):
        hal=(ROOT/"main/hal.c").read_text()
        emit=hal.split("bool npp_hal_native_emit",1)[1].split("static bool matches",1)[0]
        self.assertNotIn("vTaskDelay",emit)
        self.assertIn("release_at[report]",emit)
        self.assertIn("npp_fw_native_pulse_ms()",emit)
        self.assertIn("vTaskDelay(pdMS_TO_TICKS(2));",hal)
    def test_ui_routes(self):
        page=(ROOT/"main/page.html").read_text()
        ids=re.findall(r'\bid="([^"]+)"',page)
        self.assertEqual(len(ids),len(set(ids)))
        for key in re.findall(r'querySelector\(["\']#([^"\']+)["\']\)',page):
            self.assertIn(key,ids)
        self.assertIn('setInterval(pump,8)',page)
        self.assertIn('fileManager("/ram"',page)

if __name__=="__main__":
    unittest.main()
