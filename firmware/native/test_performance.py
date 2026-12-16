"""Static regression guards; actual USB/Wi-Fi timing requires a board."""
import base64
import csv
import gzip
import hashlib
import tempfile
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
        self.assertIn("xQueueReceive(hid_requests, &job, pdMS_TO_TICKS(2))",hal)
    def test_ui_routes(self):
        page=(ROOT/"main/page.html").read_text(encoding="utf-8")
        ids=re.findall(r'\bid="([^"]+)"',page)
        self.assertEqual(len(ids),len(set(ids)))
        for key in re.findall(r'querySelector\(["\']#([^"\']+)["\']\)',page):
            self.assertIn(key,ids)
        self.assertIn('setInterval(pump,8)',page)
        self.assertIn('fileManager("/ram"',page)

    def test_compressed_ui(self):
        from main.embed_page import build
        page = ROOT/"main/page.html"
        raw = page.read_text(encoding="utf-8").encode("utf-8")
        with tempfile.TemporaryDirectory() as work:
            header = Path(work)/"page.h"
            windows_page = Path(work)/"page.html"
            windows_page.write_bytes(raw.replace(b"\n", b"\r\n"))
            build(windows_page, header)
            text = header.read_text()
            payload = bytes(map(int, re.findall(r"\d+", text.split("{",1)[1])))
            self.assertEqual(gzip.decompress(payload), raw)
            self.assertLess(len(payload), len(raw)*0.6)
            for tag in (b"script", b"style"):
                inline = re.search(rb"<"+tag+rb">([\s\S]*?)</"+tag+rb">",raw)[1]
                self.assertIn(base64.b64encode(hashlib.sha256(inline).digest()).decode(), text)
    def test_ws_security_contract(self):
        hal = (ROOT/"main/hal.c").read_text()
        config = (ROOT/"sdkconfig.defaults").read_text()
        page = (ROOT/"main/page.html").read_text(encoding="utf-8")
        for value in ("CONFIG_HTTPD_WS_SUPPORT=y", "CONFIG_HTTPD_WS_PRE_HANDSHAKE_CB_SUPPORT=y"):
            self.assertIn(value, config)
        self.assertIn(".ws_pre_handshake_cb=ws_pre_handshake", hal)
        self.assertIn("HttpOnly; SameSite=Strict; Max-Age=10", hal)
        self.assertIn("ticket_expiry = 0", hal)
        self.assertIn("frame.len != 8", hal)
        self.assertIn("trusted_host(req)", hal)
        self.assertIn("rate_count >= 250", hal)
        self.assertIn("if(r.code===503)", page)
        self.assertIn("Lost ACK", page)
        self.assertIn("blob.size!==item.size", page)

    def test_dedicated_hid_and_power(self):
        hal = (ROOT/"main/hal.c").read_text()
        cfg = (ROOT/"sdkconfig.defaults").read_text()
        self.assertLess(hal.index('#include "freertos/FreeRTOS.h"'), hal.index('#include "freertos/queue.h"'))
        self.assertIn("CONFIG_PM_ENABLE=y", cfg)
        self.assertIn("CONFIG_ESP_DEFAULT_CPU_FREQ_MHZ_240=y", cfg)
        self.assertIn(".light_sleep_enable=false", hal)
        self.assertIn("config.core_id = 0", hal)
        self.assertIn('xTaskCreatePinnedToCore(hid_worker, "pult-hid", 4096, NULL, 6, &hid_task, 1)',hal)
        self.assertIn("xQueueCreate(1, sizeof(hid_job_t))", hal)
        self.assertIn("now_ms() < job.deadline_ms", hal)
        self.assertIn("if (!result) return ESP_FAIL", hal)
        self.assertIn("(void)dispatch_input_locked(packet)", hal)

if __name__=="__main__":
    unittest.main()
