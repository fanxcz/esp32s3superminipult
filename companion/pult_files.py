"""Pult Storage: serial transfers paired with the selected HID serial number."""
import re
import struct
import zlib
from pathlib import Path

LIMIT = 2 * 1024 * 1024


def valid(name):
    return re.fullmatch(r"[a-zA-Z0-9_-]{1,8}(?:\.[a-zA-Z0-9_-]{1,3})?", name)


def port_for(serial_number):
    from serial.tools.list_ports import comports
    ports = [p.device for p in comports() if p.vid == 0x303a and p.pid == 0x4005
             and serial_number and p.serial_number == serial_number]
    if len(ports) != 1:
        raise OSError("Не найден USB-порт Storage. Проверьте версию прошивки.")
    return ports[0]


def exchange(port, op, name="", data=b"", progress=lambda n: None):
    def read(n):
        result = port.read(n)
        if len(result) != n:
            raise OSError("Плата не ответила полностью")
        return result

    def number():
        return int.from_bytes(read(4), "little")

    def check():
        code = number()
        if code != 200:
            raise OSError({409:"Файл уже есть или недостаточно места",404:"Файл не найден",
                           503:"Память занята",500:"Ошибка записи или CRC"}.get(code,f"Ошибка {code}"))

    if op not in ("L","P","G","D") or (op != "L" and not valid(name)):
        raise ValueError("Нужно имя 8.3, например PHOTO.JPG")
    if op == "P" and not 0 < len(data) <= LIMIT:
        raise ValueError("Размер файла: от 1 байта до 2 МиБ")
    header = struct.pack("<4sc13s2xII", b"PF6!", op.encode(), name.encode("ascii"), len(data), zlib.crc32(data))
    port.write(header + struct.pack("<I",zlib.crc32(header)))
    check()
    if op == "L":
        rows = []
        while True:
            item = read(13).rstrip(b"\0").decode("ascii")
            if not item:
                return rows
            if not valid(item) or len(rows) >= 4096:
                raise ValueError("Неверный каталог")
            rows.append((item,number()))
    if op == "P":
        for i in range(0,len(data),16384):
            part = data[i:i+16384]
            if port.write(part) != len(part):
                raise OSError("Передача прервана")
            progress((i+len(part))*100/len(data))
        check()
    if op == "G":
        size = number()
        if size > LIMIT:
            raise ValueError("Файл больше 2 МиБ")
        result = bytearray()
        while len(result) < size:
            result.extend(read(min(16384,size-len(result))))
            progress(len(result)*100/size)
        if zlib.crc32(result) != number():
            raise OSError("CRC не совпала. Файл не сохранён")
        return result


def run(serial_number, op, name="", path=None, progress=lambda n: None):
    import serial
    data = b""
    if op == "P":
        with Path(path).open("rb") as f:
            data = f.read(LIMIT+1)
    with serial.Serial(port_for(serial_number),115200,timeout=6,write_timeout=6) as port:
        if op != "L":
            result = exchange(port,op,name,data,progress)
            if op == "G":
                with Path(path).open("xb") as f:
                    f.write(result)
        return exchange(port,"L")
