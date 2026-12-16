"""Pult Storage USB feature channel. All I/O runs on the desktop worker."""
import struct
import time


class UsbClient:
    def __init__(self):
        self.device = None
        self.sequence = 0
        self.serial = None

    def close(self):
        if self.device is not None:
            self.device.close()
            self.device = None

    def _read(self):
        data = bytes(self.device.get_feature_report(4, 16))
        if len(data) != 16 or data[:3] != b"\x04P\x06":
            raise OSError("Неверный ответ USB")
        return struct.unpack_from("<HHBII", data, 3)

    def status(self):
        try:
            if self.device is None:
                try:
                    import hid
                except ImportError as error:
                    raise OSError("Для USB установите hidapi") from error
                devices = [d for pid in (0x4005,0x4004) for d in hid.enumerate(0x303A, pid)
                           if d["usage_page"] == 0xFF42 and d["usage"] == 1
                           and (not self.serial or d["serial_number"] == self.serial)]
                if len(devices) != 1:
                    raise OSError("Подключите одну плату Pult Storage по USB")
                dev = hid.device()
                dev.open_path(devices[0]["path"])
                self.device = dev
                self.serial = devices[0]["serial_number"]
            seq, _, ready, total, free = self._read()
            self.sequence = seq
            return {"usb": bool(ready), "fat_capacity": total, "fat_free": free}
        except Exception:
            self.close()
            raise

    def send(self, packet):
        if not isinstance(packet, bytes) or len(packet) != 8 or packet[0] != 6:
            raise ValueError("Неверный пакет Pult")
        if self.device is None:
            raise OSError("Нет подключения USB")
        self.sequence = self.sequence % 65535 + 1
        frame = struct.pack("<BBB H 8s 3x", 4, ord("P"), 6, self.sequence, packet)
        try:
            if self.device.send_feature_report(frame) != len(frame):
                raise OSError("Ошибка записи USB")
            deadline = time.monotonic() + 0.15
            while time.monotonic() < deadline:
                seq, code, _, _, _ = self._read()
                if seq == self.sequence:
                    if code != 200:
                        raise OSError(f"Команда отклонена: {code}")
                    return
                time.sleep(.002)
            # A lost acknowledgement must never cause a duplicate key press.
            raise OSError("Нет подтверждения USB")
        except Exception:
            self.close()
            raise
