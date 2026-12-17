"""Bounded V1/V2 panel decoder. Reading a panel never sends a packet."""
import json
from pult_native import key, media

LIMIT = 4096


def text(value, limit):
    if (not isinstance(value, str) or not value.strip() or
            len(value.encode('utf-16-le')) > 2 * limit or
            any(ord(c) < 32 or ord(c) == 127 for c in value)):
        raise ValueError('Некорректное название или подпись')


def packet(button):
    if button.get('type') == 'media':
        return media(button['code'])
    return key(button['mod'], button['code'])


def decode(raw):
    if len(raw) > LIMIT:
        raise ValueError('Максимальный размер файла — 4096 байт')
    try:
        data = json.loads(raw.decode('utf-8'))
    except RecursionError as exc:
        raise ValueError('Слишком много уровней JSON') from exc
    if not isinstance(data, dict):
        raise ValueError('Ожидается объект JSON')
    v2 = 'version' in data
    fields = {'name', 'buttons'}
    button_fields = {'label', 'code', 'mod'}
    if v2:
        if type(data['version']) is not int or data['version'] != 2:
            raise ValueError('Неизвестная версия панели')
        fields.add('version')
        button_fields.update(('wide', 'type'))
    if set(data) != fields or not isinstance(data['buttons'], list) or len(data['buttons']) > 12:
        raise ValueError('Ожидается панель с 0–12 кнопками')
    text(data['name'], 32)
    for b in data['buttons']:
        if not isinstance(b, dict) or set(b) != button_fields:
            raise ValueError('Некорректные поля кнопки')
        text(b['label'], 24)
        if (type(b['code']) is not int or type(b['mod']) is not int or not 0 <= b['mod'] <= 15
                or (v2 and (type(b['wide']) is not bool or b['type'] not in ('key', 'media')))
                or (b.get('type') == 'media' and b['mod'] != 0)):
            raise ValueError('Некорректная команда HID')
        packet(b)  # Apply the wire codec's usage checks too.
    return data


def rows(buttons):
    pending = []
    for b in buttons:
        if b.get('wide') and pending:
            yield pending
            pending = []
        pending.append(b)
        if b.get('wide') or len(pending) == 2:
            yield pending
            pending = []
    if pending:
        yield pending
