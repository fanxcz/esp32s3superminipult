/*
  ESP32-S3 SuperMini — USB HID клавиатура+мышь + Wi-Fi AP + WebSocket.

  Телефон подключается к Wi-Fi "ESP32-HID-AP" (пароль 12345678),
  приложение шлёт JSON-команды на ws://192.168.4.1:8765,
  плата исполняет их как USB HID на компьютере.

  Формат команды: {"id":1,"cmd":"press","args":["CTRL+C"]}
  Ответ:          {"id":1,"ok":true,"reply":"ok"}

  Плата работает на любой ОС (Windows/Linux/macOS) — она просто
  клавиатура и мышь.

  Плата: esp32:esp32:esp32s3, USBMode=default, CDCOnBoot=cdc.
  Библиотека: WebSockets 2.7.2.
*/

#include "USB.h"
#include <atomic>
#include "USBHIDGamepad.h"
#include <Update.h>
#include "esp_ota_ops.h"
static char imageHash[65]={};
#include "USBCDC.h"
#include "USBHIDKeyboard.h"
#include "USBHIDMouse.h"
#include "RelativeMouse.h"
#include "MouseCommands.h"
#include "USBHIDConsumerControl.h"
#include <WiFi.h>
#include <WiFiUdp.h>
#include <WebSocketsServer.h>
#include <BLE.h>
#include "esp_wifi.h"
#include "esp_task_wdt.h"
#include "freertos/FreeRTOS.h"
#include "freertos/portmacro.h"
#include <WebServer.h>
#include <Preferences.h>
#include <SPI.h>
#include <SD.h>

static const char *DEF_SSID = "ESP32-HID-AP";
static const char *DEF_PASS = "12345678";
static char g_ssid[33] = "";
static char g_pass[65] = "";
static uint8_t g_channel = 6;
static const uint16_t WS_PORT = 8765;
static const uint16_t UDP_PORT = 8767;

// SD-карта (SPI): CS=10 SCK=12 MOSI=11 MISO=13
static const int SD_CS = 10, SD_SCK = 12, SD_MOSI = 11, SD_MISO = 13;
static bool sdReady = false;
#include "Drive.h"

WebServer httpServer(80);
Preferences prefs;

RelativeMouse Mouse;  // First: configure the shared HID interface for report protocol.
USBHIDKeyboard Keyboard;
USBHIDGamepad Game;
static bool rgbEnabled;
static String pinCode;
static String blePasskey;
static bool clearBleBonds;
static bool unlocked[256]={};
static uint32_t lastTry,gameTime,frames,missing;
static bool gameLive, releasePending;
static std::atomic<bool> releaseOnDisconnect{false};
static uint16_t sequenceId[256];
static bool sequenced[256];
static void neutral(){
  gameLive=!Game.send(0,0,0,0,0,0,0,0);
  releasePending = gameLive;
  gameTime=millis();
}
USBHIDConsumerControl Consumer;
WebSocketsServer webSocket = WebSocketsServer(WS_PORT);
WiFiUDP udp;
#if ARDUINO_USB_CDC_ON_BOOT
#define Console Serial
#else
static USBCDC Console(0);
#endif


static char wsReply[2048];
static size_t wsReplyLen = 0;
// echo ответов в USB-Serial: по умолчанию выкл — иначе Console.print
// может заблокироваться, если ПК не читает порт, и уронить HID-команды.
// Включается командой ECHO ON или автоматически при вводе в Console.
static bool serEcho = false;

// ---------------------------------------------------------------- утилиты

static void out(const char *s) {
  size_t n = strlen(s);
  if (wsReplyLen + n < sizeof(wsReply) - 1) {
    memcpy(wsReply + wsReplyLen, s, n);
    wsReplyLen += n;
    wsReply[wsReplyLen] = 0;
  }
  if (serEcho) Console.print(s);
}
static void outln(const char *s) { out(s); out("\n"); }
static void replyClear() { wsReply[0] = 0; wsReplyLen = 0; }

// Кириллица UTF-8 -> латиница
static String toAscii(const String &in) {
  String r;
  r.reserve(in.length());
  for (size_t i = 0; i < in.length(); i++) {
    uint8_t b = (uint8_t)in[i];
    if (b < 0x80) { r += (char)b; continue; }
    if (i + 1 >= in.length()) break;
    uint16_t k = ((uint16_t)b << 8) | (uint8_t)in[i + 1];
    i++;
    const char *v = "";
    switch (k) {
      case 0xD090: v="A";  break; case 0xD0B0: v="a";  break;
      case 0xD091: v="B";  break; case 0xD0B1: v="b";  break;
      case 0xD092: v="V";  break; case 0xD0B2: v="v";  break;
      case 0xD093: v="G";  break; case 0xD0B3: v="g";  break;
      case 0xD094: v="D";  break; case 0xD0B4: v="d";  break;
      case 0xD095: v="E";  break; case 0xD0B5: v="e";  break;
      case 0xD081: v="E";  break; case 0xD191: v="e";  break;
      case 0xD096: v="Zh"; break; case 0xD0B6: v="zh"; break;
      case 0xD097: v="Z";  break; case 0xD0B7: v="z";  break;
      case 0xD098: v="I";  break; case 0xD0B8: v="i";  break;
      case 0xD099: v="Y";  break; case 0xD0B9: v="y";  break;
      case 0xD09A: v="K";  break; case 0xD0BA: v="k";  break;
      case 0xD09B: v="L";  break; case 0xD0BB: v="l";  break;
      case 0xD09C: v="M";  break; case 0xD0BC: v="m";  break;
      case 0xD09D: v="N";  break; case 0xD0BD: v="n";  break;
      case 0xD09E: v="O";  break; case 0xD0BE: v="o";  break;
      case 0xD09F: v="P";  break; case 0xD0BF: v="p";  break;
      case 0xD0A0: v="R";  break; case 0xD180: v="r";  break;
      case 0xD0A1: v="S";  break; case 0xD181: v="s";  break;
      case 0xD0A2: v="T";  break; case 0xD182: v="t";  break;
      case 0xD0A3: v="U";  break; case 0xD183: v="u";  break;
      case 0xD0A4: v="F";  break; case 0xD184: v="f";  break;
      case 0xD0A5: v="H";  break; case 0xD185: v="h";  break;
      case 0xD0A6: v="C";  break; case 0xD186: v="c";  break;
      case 0xD0A7: v="Ch"; break; case 0xD187: v="ch"; break;
      case 0xD0A8: v="Sh"; break; case 0xD188: v="sh"; break;
      case 0xD0A9: v="Sch";break; case 0xD189: v="sch";break;
      case 0xD0AA: v="";   break; case 0xD18A: v="";   break;
      case 0xD0AB: v="Y";  break; case 0xD18B: v="y";  break;
      case 0xD0AC: v="";   break; case 0xD18C: v="";   break;
      case 0xD0AD: v="E";  break; case 0xD18D: v="e";  break;
      case 0xD0AE: v="U";  break; case 0xD18E: v="u";  break;
      case 0xD0AF: v="Ya"; break; case 0xD18F: v="ya"; break;
      default: v=""; break;
    }
    r += v;
  }
  return r;
}

// ---------------------------------------------------------------- HID

static void typeText(const char *s) {
  String text = toAscii(String(s));
  for (size_t i = 0; i < text.length(); i++) {
    char c = text[i];
    if (c == '\n') Keyboard.write(KEY_RETURN);
    else if (c == '\t') Keyboard.write(KEY_TAB);
    else if (c >= 32 && c < 127) Keyboard.write(c);
    delay(2);
  }
}

// ---------------------------------------------------------------- раскладка/кириллица
// Переключение EN<->RU на ПК: Alt+Shift (стандарт для русской Windows).
// type сам определяет кириллицу в UTF-8 и переключает раскладку по мере надобности.

static bool layoutRu = false;

static void setLayout(bool ru) {
  if (layoutRu == ru) return;
  Keyboard.press(KEY_LEFT_ALT);
  Keyboard.press(KEY_LEFT_SHIFT);
  delay(80);
  Keyboard.release(KEY_LEFT_SHIFT);
  Keyboard.release(KEY_LEFT_ALT);
  layoutRu = ru;
  delay(150);                         // даём ОС переключиться
}

static void tapUsage(uint8_t usage, bool shift) {
  if (shift) Keyboard.pressRaw(0xE1);
  Keyboard.pressRaw(usage);
  delay(20);
  Keyboard.releaseRaw(usage);
  if (shift) Keyboard.releaseRaw(0xE1);
  delay(8);
}

// ЙЦУКЕН -> US-раскладка: 32 буквы + точка. usage: буквы 0x04..0x1D,
// пунктуация по HID usage ID.
static const uint16_t RU_LETTERS[32] = {
  0x0439,0x0446,0x0443,0x043A,0x0435,0x043D,0x0433,0x0448,0x0449,0x0437,0x0445,0x044A, // йцукенгшщзхъ
  0x0444,0x044B,0x0432,0x0430,0x043F,0x0440,0x043E,0x043B,0x0434,0x0436,0x044D,       // фывапролджэ
  0x044F,0x0447,0x0441,0x043C,0x0438,0x0442,0x044C,0x0431,0x044E                        // ячсмитьбю
};
static const char US_ORDER[] = "qwertyuiopasdfghjklzxcvbnm"; // буквы по порядку клавиш
// Пунктуация в RU-раскладке: символ -> usage,shift
struct RuKey { char ch; uint8_t usage; bool shift; };
static const RuKey RU_PUNCT[] = {
  {'.',0x38,false},{',',0x38,true},{'!',0x1E,true},{'?',0x24,true},
  {':',0x23,true},{';',0x21,true},{'(',0x26,true},{')',0x27,true},
  {'-',0x2D,false},{'=',0x2E,false},{'+',0x2E,true},{'_',0x2D,true},
  {'"',0x1F,true},{'%',0x22,true},{'&',0x24,true},{'*',0x25,true},{'#',0x20,true}
};

// Буква кириллицы -> HID usage (по клавише ЙЦУКЕН)
static int cyrUsage(uint16_t cp, bool &shift) {
  shift = false;
  uint16_t low = cp;
  if (low >= 0x0500 && low <= 0x042F) { low += 0x20; shift = true; }   // А-Я -> а-я + shift
  if (low == 0x0410) { shift = true; low = 0x0451; }                  // Ё
  if (low == 0x0451) { return 0x35; }                                 // ё -> `
  if (low < 0x0430 || low > 0x044F) return -1;
  // порядок русского алфавита без ё:
  // а б в г д е ж з и й к л м н о п р с т у ф х ц ч ш щ ъ ы ь э ю я
  // но клавиши идут в порядке ЙЦУКЕН — поэтому индекс через RU_LETTERS
  for (int i = 0; i < 32; i++) {
    if (RU_LETTERS[i] == low) {
      // i-я буква в порядке клавиш; usage = позиция в US-ряду
      // US порядок клавиш (буквы+пункт): q w e r t y u i o p [ ] a s d f g h j k l ; ' z x c v b n m , . /
      // буквы q..z имеют usage 0x04..0x1D; пункт: [=0x2F ]=0x30 ;=0x33 '=0x34 ,=0x36 .=0x37 /=0x38
      static const uint8_t KEYSEQ[33] = {
        'q','w','e','r','t','y','u','i','o','p',0x2F,0x30,
        'a','s','d','f','g','h','j','k','l',0x33,0x34,
        'z','x','c','v','b','n','m',0x36,0x37,0x38
      };
      uint8_t k = KEYSEQ[i];
      if (k >= 'a' && k <= 'z') return k - 'a' + 0x04;
      return k;
    }
  }
  return -1;
}

static int ruPunctFor(char c, uint8_t &usage, bool &shift) {
  for (size_t i = 0; i < sizeof(RU_PUNCT)/sizeof(RU_PUNCT[0]); i++) {
    if (RU_PUNCT[i].ch == c) { usage = RU_PUNCT[i].usage; shift = RU_PUNCT[i].shift; return 1; }
  }
  return 0;
}

// Умная печать: UTF-8, кириллица -> ЙЦУКЕН, остальное -> EN раскладка.
static void typeSmartText(const char *s, int delayMs) {
  const uint8_t *p = (const uint8_t *)s;
  while (*p) {
    esp_task_wdt_reset();   // длинный текст не должен убивать watchdog
    uint32_t cp; int len = 1;
    if (*p < 0x80) { cp = *p; }
    else if ((*p & 0xE0) == 0xC0 && p[1]) { cp = ((p[0] & 0x1F) << 6) | (p[1] & 0x3F); len = 2; }
    else { p++; continue; }
    p += len;

    bool cyr = (cp >= 0x0400 && cp <= 0x04FF);
    if (cyr) {
      setLayout(true);
      bool sh = false;
      int usage = cyrUsage((uint16_t)cp, sh);
      if (usage >= 0) tapUsage((uint8_t)usage, sh);
    } else if (cp == ' ' || cp == '\n' || cp == '\t' || (cp >= '0' && cp <= '9')) {
      // нейтральные — одинаковы в обеих раскладках
      if (cp == '\n') tapUsage(0x28, false);
      else if (cp == '\t') tapUsage(0x2B, false);
      else if (cp == ' ') tapUsage(0x2C, false);
      else { // цифра
        int d = cp - '0';
        tapUsage(d == 0 ? 0x27 : 0x1D + d, false);
      }
    } else {
      // ASCII буква/пунктуация
      uint8_t rusage = 0; bool rshift = false;
      int rfound = (cp < 128) ? ruPunctFor((char)cp, rusage, rshift) : 0;
      if (layoutRu && rfound) {
        tapUsage(rusage, rshift);
      } else {
        setLayout(false);
        if (cp == '\n') Keyboard.write(KEY_RETURN);
        else if (cp >= 32 && cp < 127) Keyboard.write((char)cp);
      }
    }
    delay(delayMs);
  }
}

static bool keyByName(const String &raw, uint8_t &code, bool &isModifier) {
  String n = raw; n.toUpperCase(); isModifier = false;
  if (n=="CTRL"||n=="CONTROL") { code=KEY_LEFT_CTRL;  isModifier=true; return true; }
  if (n=="SHIFT")              { code=KEY_LEFT_SHIFT; isModifier=true; return true; }
  if (n=="ALT")                { code=KEY_LEFT_ALT;   isModifier=true; return true; }
  if (n=="GUI"||n=="WIN"||n=="CMD"||n=="META"||n=="SUPER") { code=KEY_LEFT_GUI; isModifier=true; return true; }
  if (n=="ENTER"||n=="RETURN") { code=KEY_RETURN; return true; }
  if (n=="ESC"||n=="ESCAPE")   { code=KEY_ESC; return true; }
  if (n=="TAB")                { code=KEY_TAB; return true; }
  if (n=="SPACE")              { code=' '; return true; }
  if (n=="BACKSPACE"||n=="BKSP") { code=KEY_BACKSPACE; return true; }
  if (n=="DELETE"||n=="DEL")   { code=KEY_DELETE; return true; }
  if (n=="INSERT"||n=="INS")   { code=KEY_INSERT; return true; }
  if (n=="HOME")               { code=KEY_HOME; return true; }
  if (n=="END")                { code=KEY_END; return true; }
  if (n=="PAGEUP"||n=="PGUP")  { code=KEY_PAGE_UP; return true; }
  if (n=="PAGEDOWN"||n=="PGDN"){ code=KEY_PAGE_DOWN; return true; }
  if (n=="UP")                 { code=KEY_UP_ARROW; return true; }
  if (n=="DOWN")               { code=KEY_DOWN_ARROW; return true; }
  if (n=="LEFT")               { code=KEY_LEFT_ARROW; return true; }
  if (n=="RIGHT")              { code=KEY_RIGHT_ARROW; return true; }
  if (n=="CAPSLOCK")           { code=KEY_CAPS_LOCK; return true; }
  if (n=="PRINTSCREEN"||n=="PRTSC"||n=="PRTSCR"||n=="PRINT") { code=KEY_PRINT_SCREEN; return true; }
  if (n=="SCROLLLOCK"||n=="SCRLOCK") { code=KEY_SCROLL_LOCK; return true; }
  if (n=="PAUSE"||n=="BREAK")  { code=KEY_PAUSE; return true; }
  if(n.length()==3 && n.startsWith("KP") && isdigit(n[2])){code=n[2]=='0'?KEY_KP_0:KEY_KP_1+n[2]-'1';return true;}
  if(n=="KPDOT"){code=KEY_KP_DOT;return true;}
  if(n=="KPENTER"){code=KEY_KP_ENTER;return true;}
  if(n=="KPPLUS"){code=KEY_KP_PLUS;return true;}
  if(n=="KPMINUS"){code=KEY_KP_MINUS;return true;}
  if (n=="NUMLOCK"||n=="NUMLCK") { code=KEY_NUM_LOCK; return true; }
  if (n=="MENU"||n=="APPS")    { code=KEY_MENU; return true; }
  if (n.length()>=2 && n[0]=='F') {
    int num = n.substring(1).toInt();
    if (num>=1 && num<=12) { code=KEY_F1+(num-1); return true; }
    if (num>=13 && num<=24) { code=KEY_F13+(num-13); return true; }
  }
  // Буквы в комбо — только строчные: press('C') добавил бы SHIFT и сломал сочетание
  if (n.length()==1) { code=(uint8_t)tolower((unsigned char)n[0]); return true; }
  return false;
}

static void tapHid(uint8_t usage) {
  Keyboard.pressRaw(usage);
  delay(40);
  Keyboard.releaseRaw(usage);
}

// Consumer Control (медиа-клавиши): press -> delay -> release
static void tapConsumer(uint16_t usage) {
  Consumer.press(usage);
  delay(50);
  Consumer.release();
}

static bool parseCombo(const char *combo, uint8_t *codes, int maxCount, int &count) {
  char buffer[96];
  if (!combo || strlen(combo) >= sizeof(buffer)) {
    outln("err: key combination too long");
    return false;
  }
  strlcpy(buffer, combo, sizeof(buffer));
  count = 0;
  for (char *token = buffer; token;) {
    char *next = strchr(token, '+');
    if (next) *next++ = 0;
    while (*token == ' ' || *token == '\t') ++token;
    char *end = token + strlen(token);
    while (end > token && (end[-1] == ' ' || end[-1] == '\t')) *--end = 0;
    if (!*token || count == maxCount) {
      outln("err: invalid key combination");
      return false;
    }
    uint8_t code;
    bool modifier;
    if (!keyByName(String(token), code, modifier)) {
      out("unknown key: "); outln(token);
      return false;
    }
    codes[count++] = code;
    token = next;
  }
  return PultPolicy::keyboardChordAllowed(count);
}

static void pressCombo(const char *combo) {
  uint8_t codes[10]; int count = 0;
  if (!parseCombo(combo, codes, 10, count)) return;
  for (int i=0;i<count-1;i++) Keyboard.press(codes[i]);
  delay(12);
  Keyboard.press(codes[count-1]);
  delay(25);
  Keyboard.release(codes[count-1]);
  for (int i=count-2;i>=0;i--) Keyboard.release(codes[i]);
  outln("ok");
}

static void holdCombo(const char *combo, bool down) {
  uint8_t codes[10]; int count = 0;
  if (!parseCombo(combo, codes, 10, count)) return;
  if (down) for (int i=0;i<count;i++) Keyboard.press(codes[i]);
  else      for (int i=count-1;i>=0;i--) Keyboard.release(codes[i]);
  outln("ok");
}

// ---------------------------------------------------------------- команды

static uint32_t lastPointerInput = 0;

static bool needsUsbHost(const char *command) {
  static const char *const names[] = {
    "TYPE", "TYPED", "LAYOUT", "PRESS", "KEY", "KEYDOWN", "HOLD",
    "MOVE", "MOVE_SMOOTH", "CLICK", "DCLICK", "DOWN", "SCROLL", "DRAG",
    "VOLUP", "VOLDOWN", "MUTE", "PLAY", "PLAYPAUSE", "PAUSE", "NEXT", "PREV",
    "STOPMEDIA", "BRIGHTNESS_UP", "BRIGHTNESS_DOWN",
    "LOCK", "DESKTOP", "TASKMGR", "ALT_TAB", "PASTE", "OPEN"
  };
  for (const char *name : names) {
    if (!strcmp(command, name)) return true;
  }
  return false;
}

static void handleCommand(char *line) {
  while (*line==' '||*line=='\t') line++;
  size_t l = strlen(line);
  while (l>0 && (line[l-1]=='\r'||line[l-1]==' '||line[l-1]=='\t')) line[--l]=0;
  if (!l) return;
  char *arg = strchr(line, ' ');
  if (arg) { *arg++=0; while (*arg==' ') arg++; }
  for (char *p = line; *p; p++) *p = (char)toupper((unsigned char)*p); // команда -> UPPER, arg сохраняет регистр

  if (!USB && needsUsbHost(line)) {
    outln("err: usb host");
    return;
  }

  if (!strcmp(line, "GAME")) {
    const char *cursor = arg;
    int report[5];
    for (int index = 0; index < 5; ++index) {
      if (!MouseCommands::integer(cursor, report[index])) {
        outln("err: game");
        return;
      }
    }
    if (*cursor || !PultPolicy::gameReportAllowed(report[0], report[1], report[2], report[3], report[4])) {
      outln("err: game");
      return;
    }
    gameTime = millis();
    const bool sent = USB && Game.send(report[0], report[1], report[2], report[3], 0, 0, 0,
                                       static_cast<uint32_t>(report[4]));
    // If transmission failed, keep the neutral-release watchdog armed.
    releasePending = !sent;
    gameLive = !sent || report[0] || report[1] || report[2] || report[3] || report[4];
    outln(sent ? "ok" : "err: game USB");
    return;
  }
  if(!strcmp(line,"PAN")){
    int n;const char *q=arg;
    if(!MouseCommands::integer(q,n)||*q){outln("err: pan");return;}
    outln(Mouse.pan(MouseCommands::clamp(n,-127,127))?"ok":"err: usb mouse report");return;
  }
  if (const char *reply = MouseCommands::run(Mouse, [](unsigned ms) { delay(ms); }, line, arg)) {
    if (!strcmp(reply, "ok")) lastPointerInput = millis();
    outln(reply);
    return;
  }
  if (!strcmp(line, "MOUSE_DIAG")) {
    char report[128];
    snprintf(report, sizeof(report), "USB=%s HID=%s mouse_sent=%lu mouse_errors=%lu FW=5.0.0",
             USB ? "connected" : "disconnected", Mouse.ready() ? "ready" : "waiting",
             static_cast<unsigned long>(Mouse.sentCount()), static_cast<unsigned long>(Mouse.errorCount()));
    outln(report);
    return;
  }

  if      (strcmp(line, "PING") == 0) outln("pong");
  else if (strcmp(line, "ECHO") == 0) {
    if (arg) { String a(arg); a.toUpperCase(); serEcho = (a=="ON"||a=="1"); }
    else serEcho = !serEcho;
    out("echo="); outln(serEcho ? "on" : "off");
  }
  else if (strcmp(line, "HELP") == 0) outln("ping|type|typed|press|keydown|keyup|release|move|move_smooth|click|dclick|down|up|scroll|drag|volup|voldown|mute|lock|desktop|taskmgr|alt_tab|paste|open|panic|status");
  else if (strcmp(line, "TYPE") == 0) { if (arg) { typeSmartText(arg, 2); outln("ok"); } else outln("usage: type <text>"); }
  else if (strcmp(line, "TYPED") == 0) {
    if (!arg) { outln("usage: typed <text> [delay]"); return; }
    int delayMs = 12;
    // delay — только ПОСЛЕДНИЙ токен и только если это число 1..200:
    // "typed hello world 12" -> text="hello world", delay=12
    // "typed call 911"       -> 911>200, печатается целиком
    char *last = strrchr(arg, ' ');
    if (last && last > arg) {
      char *tail = last + 1;
      int v = atoi(tail);
      bool num = v > 0 && v <= 200;
      for (char *q = tail; num && *q; q++) if (!isdigit((unsigned char)*q)) num = false;
      if (num) { *last = 0; while (last > arg && last[-1] == ' ') *--last = 0; delayMs = v; }
    }
    typeSmartText(arg, delayMs);
    outln("ok");
  }
  else if (strcmp(line, "LAYOUT") == 0) {
    if (!arg) { out("layout="); outln(layoutRu ? "ru" : "en"); }
    else {
      String a(arg); a.toUpperCase();
      if (a=="RU") setLayout(true);
      else if (a=="EN") setLayout(false);
      else if (a=="TOGGLE") setLayout(!layoutRu);
      out("layout="); outln(layoutRu ? "ru" : "en");
    }
  }
  else if (strcmp(line, "SETTIME") == 0) {
    // settime <unix_epoch> [tz_hours] — часы для AT-расписания
    if (!arg) { outln("usage: settime <epoch> [tz]"); }
    else {
      long ep = atol(arg);
      char *sp = strchr(arg, ' ');
      int tz = sp ? atoi(sp + 1) : 3;
      prefs.begin("sys", false);
      prefs.putLong("epoch", ep);
      prefs.end();
      char tzbuf[16];
      snprintf(tzbuf, sizeof(tzbuf), "UTC%c%d", tz >= 0 ? '-' : '+', abs(tz));
      setenv("TZ", tzbuf, 1); tzset();
      time_t t = ep > 1000000000 ? (time_t)ep : time(nullptr);
      time(&t);
      struct tm *tmv = localtime(&t);
      char tb[24]; strftime(tb, sizeof(tb), "%H:%M:%S", tmv);
      out("time="); outln(tb);
    }
  }
  else if (strcmp(line, "TIME") == 0) {
    time_t t = time(nullptr);
    struct tm *tmv = localtime(&t);
    char tb[24]; strftime(tb, sizeof(tb), "%Y-%m-%d %H:%M:%S", tmv);
    outln(tb);
  }
  else if (strcmp(line, "AT") == 0) {
    // at            — список
    // at HH:MM <cmd> — добавить (слоты 0-3)
    // at clr        — очистить
    if (!arg) {
      prefs.begin("sched", true);
      for (int i = 0; i < 4; i++) {
        String s = prefs.getString(("s" + String(i)).c_str(), "");
        if (s.length()) { out("at"); out(String(i).c_str()); out(": "); outln(s.c_str()); }
      }
      prefs.end();
    } else {
      String a(arg); a.toUpperCase();
      if (a == "CLR") {
        prefs.begin("sched", false);
        for (int i = 0; i < 4; i++) prefs.putString(("s" + String(i)).c_str(), "");
        prefs.end();
        outln("cleared");
      } else {
        // формат: HH:MM команда...
        int colon = arg[2] == ':' ? 2 : arg[1] == ':' ? 1 : -1;
        if (colon < 0 || arg[colon+1] != ' ') { outln("usage: at HH:MM <cmd>"); }
        else {
          String ent = String(arg); ent.trim();
          prefs.begin("sched", false);
          int slot = -1;
          for (int i = 0; i < 4; i++) {
            if (prefs.getString(("s" + String(i)).c_str(), "").isEmpty()) { slot = i; break; }
          }
          if (slot < 0) slot = 0;
          prefs.putString(("s" + String(slot)).c_str(), ent.c_str());
          prefs.end();
          out("at saved slot "); outln(String(slot).c_str());
        }
      }
    }
  }
  else if (strcmp(line, "PRESS") == 0||strcmp(line, "KEY") == 0) { if (arg) pressCombo(arg); else outln("usage: press CTRL+C"); }
  else if (strcmp(line, "KEYDOWN") == 0||strcmp(line, "HOLD") == 0) { if (arg) holdCombo(arg,true); else outln("usage: keydown CTRL"); }
  else if (strcmp(line, "KEYUP") == 0) { if (arg) holdCombo(arg,false); else outln("usage: keyup CTRL"); }
  else if (strcmp(line, "RELEASE") == 0) { Keyboard.releaseAll(); outln("ok"); }
  else if (!strcmp(line, "PANIC")) {
    Keyboard.releaseAll();
    neutral();
    const bool mouseReleased = Mouse.release(MOUSE_ALL);
    Consumer.release();
    outln(mouseReleased ? "ok" : "err: usb mouse report");
  }
  else if (strcmp(line, "STATUS") == 0) {
    out("ssid="); out(g_ssid); out(" ip=");
    outln(WiFi.softAPIP().toString().c_str());
    outln("proto=3");
    out("stations="); outln(String(WiFi.softAPgetStationNum()).c_str());
  }
  else if (strcmp(line, "VOLUP") == 0) { tapConsumer(CONSUMER_CONTROL_VOLUME_INCREMENT); outln("ok"); }
  else if (strcmp(line, "VOLDOWN") == 0) { tapConsumer(CONSUMER_CONTROL_VOLUME_DECREMENT); outln("ok"); }
  else if (strcmp(line, "MUTE") == 0) { tapConsumer(CONSUMER_CONTROL_MUTE); outln("ok"); }
  else if (strcmp(line, "PLAY") == 0||strcmp(line, "PLAYPAUSE") == 0) { tapConsumer(CONSUMER_CONTROL_PLAY_PAUSE); outln("ok"); }
  else if (strcmp(line, "PAUSE") == 0) { tapConsumer(CONSUMER_CONTROL_PLAY_PAUSE); outln("ok"); }
  else if (strcmp(line, "NEXT") == 0) { tapConsumer(CONSUMER_CONTROL_SCAN_NEXT); outln("ok"); }
  else if (strcmp(line, "PREV") == 0) { tapConsumer(CONSUMER_CONTROL_SCAN_PREVIOUS); outln("ok"); }
  else if (strcmp(line, "STOPMEDIA") == 0) { tapConsumer(CONSUMER_CONTROL_STOP); outln("ok"); }
  else if (strcmp(line, "BRIGHTNESS_UP") == 0) { tapConsumer(CONSUMER_CONTROL_BRIGHTNESS_INCREMENT); outln("ok"); }
  else if (strcmp(line, "BRIGHTNESS_DOWN") == 0) { tapConsumer(CONSUMER_CONTROL_BRIGHTNESS_DECREMENT); outln("ok"); }
  else if (strcmp(line, "STATS") == 0) {
    String j = "{\"uptime_ms\":" + String(millis());
    j += ",\"fw\":\"5.0.0\"";
    j += ",\"protocol\":3";
#if PULT_NPP_FIRMWARE
    j += ",\"engine\":\"npp-policy\"";
#else
    j += ",\"engine\":\"arduino\"";
#endif
    j += ",\"frames\":" + String(frames) + ",\"gaps\":" + String(missing);
    j += ",\"hid_sent\":" + String(Mouse.sentCount()) + ",\"hid_err\":" + String(Mouse.errorCount());
    j += ",\"reset\":" + String((int)esp_reset_reason()) + ",\"slot\":\"" + String(esp_ota_get_running_partition()->label) + "\"";
    j += ",\"pin_set\":" + String(pinCode.length()?1:0) + ",\"image\":\"" + String(imageHash) + "\"";
    j += ",\"disk\":\"" + String(externalDisk?"microSD":"PULT") + "\",\"blocks\":" + String(sectors);
    j += ",\"io_errors\":" + String(ioErrors) + ",\"ejected\":" + String(ejected?1:0);
    j += ",\"ota_kib\":" + String(esp_partition_find_first(ESP_PARTITION_TYPE_APP,ESP_PARTITION_SUBTYPE_APP_OTA_1,nullptr)?esp_ota_get_running_partition()->size/1024:0);
    j += USB ? ",\"usb\":true" : ",\"usb\":false";
    j += ",\"free_heap\":" + String(ESP.getFreeHeap());
    j += ",\"min_heap\":" + String(ESP.getMinFreeHeap());
    j += ",\"temp_c\":" + String(temperatureRead(), 1);
    j += ",\"clients\":" + String(webSocket.connectedClients());
    j += ",\"channel\":" + String(WiFi.channel());
    wifi_sta_list_t clients{};
    if(esp_wifi_ap_get_sta_list(&clients)==ESP_OK && clients.num==1)
      j += ",\"rssi\":" + String(clients.sta[0].rssi);
    j += ",\"stations\":" + String(WiFi.softAPgetStationNum());
    j += ",\"ip\":\"" + WiFi.softAPIP().toString() + "\"}";
    outln(j.c_str());
  }
  else if (strcmp(line, "LOCK") == 0) { pressCombo("WIN+L"); }
  else if (strcmp(line, "DESKTOP") == 0) { pressCombo("WIN+D"); }
  else if (strcmp(line, "TASKMGR") == 0) { pressCombo("CTRL+SHIFT+ESC"); }
  else if (strcmp(line, "ALT_TAB") == 0) { pressCombo("ALT+TAB"); }
  else if (strcmp(line, "PASTE") == 0) { pressCombo("CTRL+V"); }
  else if (strcmp(line, "OPEN") == 0) {
    if (arg) {
      pressCombo("WIN+R"); delay(350);
      typeText(arg); delay(250);
      pressCombo("ENTER");
    } else outln("usage: open <url|program>");
  }
  else if (strcmp(line, "SETNET") == 0) {
    // setnet <ssid> <pass> [chan] — сохраняет в NVS и перезапускает AP
    if (!arg) { outln("usage: setnet <ssid> <pass> [chan]"); }
    else {
      char *sp = strchr(arg, ' ');
      if (!sp) { outln("usage: setnet <ssid> <pass> [chan]"); }
      else {
        *sp++ = 0;
        while (*sp == ' ') sp++;
        char *sp2 = strchr(sp, ' ');
        int ch = g_channel;
        String pass = sp;
        if (sp2) { *sp2 = 0; ch = atoi(sp2 + 1); }
        if (pass.length() < 8) { outln("pass too short"); }
        else if (ch < 1 || ch > 13) { outln("bad channel"); }
        else {
          saveNetConfig(arg, pass.c_str(), (uint8_t)ch);
          outln("saved - AP restarting");
          delay(300);
          applyAp();
        }
      }
    }
  }
  else if (strcmp(line, "SDINFO") == 0) {
    if (!sdReady) { outln("sd: not found"); }
    else {
      out("sd: total="); out(String(SD.totalBytes() / 1048576).c_str()); out("MB free=");
      outln(String(SD.usedBytes() / 1048576).c_str()); out("MB");
    }
  }
  else if (strcmp(line, "SDLS") == 0) {
    if (!sdReady) { outln("sd: not found"); }
    else {
      File root = SD.open("/");
      File f = root.openNextFile();
      int n = 0;
      while (f && n < 50) {
        out(f.name()); out(f.isDirectory() ? "/" : " "); out(String(f.size()).c_str()); out("\n");
        f = root.openNextFile();
        n++;
      }
      outln("---");
    }
  }
  else if (strcmp(line, "SDCAT") == 0) {
    if (!arg) { outln("usage: sdcat <file>"); }
    else if (!sdReady) { outln("sd: not found"); }
    else {
      File f = SD.open(arg);
      if (!f) { outln("sd: no file"); }
      else {
        char buf[256];
        int total = 0;
        while (f.available() && total < 1400) {
          int r = f.readBytes(buf, sizeof(buf) - 1);
          if (r <= 0) break;
          buf[r] = 0;
          out(buf);
          total += r;
        }
        f.close();
        out("\n--- eof ---\n");
      }
    }
  }
  else if (strcmp(line, "SDWRITE") == 0) {
    // sdwrite <file> <text>
    if (!arg) { outln("usage: sdwrite <file> <text>"); }
    else if (!sdReady) { outln("sd: not found"); }
    else {
      char *sp = strchr(arg, ' ');
      if (!sp) { outln("usage: sdwrite <file> <text>"); }
      else {
        *sp++ = 0;
        while (*sp == ' ') sp++;
        File f = SD.open(arg, FILE_WRITE);
        if (!f) { outln("sd: cannot open"); }
        else {
          f.print(sp);
          f.close();
          outln("written");
        }
      }
    }
  }
  else if (strcmp(line, "RESTART") == 0 || strcmp(line, "REBOOT") == 0) {
    outln("reboot...");
    delay(200);
    ESP.restart();
  }
  else { out("unknown: "); outln(line); }
}

// ---------------------------------------------------------------- JSON

// ---------------------------------------------------------------- JSON без String
// Горячий путь WS (десятки команд/сек при движении мыши): парсим прямо
// из char-буфера, без единой аллокации в куче.

static const char *jsonKey(const char *s, const char *key) {
  char pat[24];
  snprintf(pat, sizeof(pat), "\"%s\"", key);
  const char *p = strstr(s, pat);
  if (!p) return nullptr;
  p += strlen(pat);
  while (*p == ' ' || *p == '\t') p++;
  if (*p != ':') return nullptr;
  p++;
  while (*p == ' ' || *p == '\t') p++;
  return p;
}

// читает JSON-строку (с unescape) в dst; возвращает указатель после закрывающей кавычки
static const char *jsonStr(const char *p, char *dst, size_t cap) {
  if (!p || *p != '"') return nullptr;
  p++;
  size_t n = 0;
  while (*p && *p != '"') {
    char c = *p++;
    if (c == '\\' && *p) {
      char e = *p++;
      if (e == 'n') c = '\n'; else if (e == 't') c = '\t'; else if (e == 'r') c = '\r';
      else c = e;
    }
    if (n + 1 < cap) dst[n++] = c;
  }
  dst[n] = 0;
  return *p == '"' ? p + 1 : p;
}

static void jsonNum(const char *p, char *dst, size_t cap) {
  size_t n = 0;
  if (p && *p == '-') { if (n + 1 < cap) dst[n++] = '-'; p++; }
  while (p && isdigit((unsigned char)*p)) {
    if (n + 1 < cap) dst[n++] = *p;
    p++;
  }
  if (!n) { dst[0] = '0'; n = 1; }
  dst[n] = 0;
}

// ---------------------------------------------------------------- WS

static void webSocketEvent(uint8_t num, WStype_t type, uint8_t *payload, size_t length) {
  switch (type) {
    case WStype_DISCONNECTED:
      if(unlocked[num])releaseOnDisconnect=true;
      unlocked[num]=false;
      return;
    case WStype_BIN: {
      PultPolicy::MotionFrame packet{};
      if (!PultPolicy::decodeMotionFrame(payload, length, unlocked[num], packet)) return;
      const uint16_t id = packet.id;
      const int x = packet.x, y = packet.y;
      if(sequenced[num])missing+=PultPolicy::motionSequenceGap(sequenceId[num], id);
      sequenceId[num]=id; sequenced[num]=true; frames++;
      char line[48],response[128];
      snprintf(line,sizeof(line),"move %d %d",x,y);
      replyClear();handleCommand(line);
      if(wsReplyLen && wsReply[wsReplyLen-1]=='\n')wsReply[--wsReplyLen]=0;
      snprintf(response,sizeof(response),"{\"id\":%u,\"reply\":\"%s\"}",id,wsReply);
      webSocket.sendTXT(num,(uint8_t*)response,strlen(response));return;
    }
    case WStype_CONNECTED: {
      sequenced[num]=false;
      unlocked[num]=!pinCode.length();
      char hello[96];
      snprintf(hello, sizeof(hello), "{\"event\":\"hello\",\"ssid\":\"%s\"}", g_ssid);
      webSocket.sendTXT(num, (uint8_t *)hello, strlen(hello));
      break;
    }
    case WStype_TEXT: {
      static char msgBuf[1536];
      size_t ml = length < sizeof(msgBuf) - 1 ? length : sizeof(msgBuf) - 1;
      memcpy(msgBuf, payload, ml);
      msgBuf[ml] = 0;

      const char *p;
      char ev[16];
      if ((p = jsonKey(msgBuf, "event")) && jsonStr(p, ev, sizeof(ev))) {
        if (!strcmp(ev, "ping")) {
          char tb[20];
          jsonNum(jsonKey(msgBuf, "ts"), tb, sizeof(tb));
          char pong[96];
          snprintf(pong, sizeof(pong), "{\"event\":\"pong\",\"ts\":%s}", tb);
          webSocket.sendTXT(num, (uint8_t *)pong, strlen(pong));
          return;
        }
        if (!strcmp(ev, "pong")) return;
      }

      char cmd[64], idb[20];
      if (!(p = jsonKey(msgBuf, "cmd")) || !jsonStr(p, cmd, sizeof(cmd))) return;
      jsonNum(jsonKey(msgBuf, "id"), idb, sizeof(idb));

      char line[1200] = {0};
      strlcpy(line, cmd, sizeof(line));
      if ((p = jsonKey(msgBuf, "args")) && *p == '[') {
        p++;
        for (int i = 0; i < 8 && *p; i++) {
          while (*p == ' ' || *p == ',' || *p == '\t') p++;
          if (*p == ']' || !*p) break;
          if (*p == '"') {
            char ab[256];
            p = jsonStr(p, ab, sizeof(ab));
            strlcat(line, " ", sizeof(line));
            strlcat(line, ab, sizeof(line));
          } else p++;
        }
      }
      replyClear();
      if(!unlocked[num]){
        if(!strncmp(line,"auth ",5) && (!lastTry || millis()-lastTry>=1500)){
          lastTry=millis();
          unlocked[num]=pinCode.equals(line+5);
        }
        outln(unlocked[num]?"ok":"err: PIN");
      } else if(!strncmp(line,"auth ",5))outln("ok");
      else handleCommand(line);

      // ответ: {"id":N,"ok":true,"reply":"<escaped>"} — в статический буфер
      static char outBuf[2600];
      int o = snprintf(outBuf, sizeof(outBuf), "{\"id\":%s,\"ok\":true,\"reply\":\"", idb);
      for (size_t i = 0; wsReply[i] && o < (int)sizeof(outBuf) - 8; i++) {
        char c = wsReply[i];
        const char *e2 = nullptr;
        char tmp[8];
        if (c == '"') e2 = "\\\"";
        else if (c == '\\') e2 = "\\\\";
        else if (c == '\n') e2 = "\\n";
        else if (c == '\r') e2 = "\\r";
        else if (c == '\t') e2 = "\\t";
        else if ((unsigned char)c < 0x20) {
          snprintf(tmp, sizeof(tmp), "\\u%04x", (unsigned char)c);
          e2 = tmp;
        }
        if (e2) {
          size_t l = strlen(e2);
          if (o + (int)l < (int)sizeof(outBuf) - 2) { memcpy(outBuf + o, e2, l); o += l; }
        } else outBuf[o++] = c;
      }
      o += snprintf(outBuf + o, sizeof(outBuf) - o, "\"}");
      webSocket.sendTXT(num, (uint8_t *)outBuf, (size_t)o);
      break;
    }
    default:
      break;
  }
}

// ---------------------------------------------------------------- BLE
// Тот же текстовый протокол команд, что и serial/WS:
//   "press CTRL+C", "move 10 5", "click l", "volup" ...
// UUIDs — Nordic UART Service (NUS), приложение пишет в RX, читает TX.

#define NUS_SERVICE_UUID "6e400001-b5a3-f393-e0a9-e50e24dcca9e"
#define NUS_SECURE_UUID "6e400011-b5a3-f393-e0a9-e50e24dcca9e"
#define NUS_RX_UUID      "6e400002-b5a3-f393-e0a9-e50e24dcca9e"
#define NUS_TX_UUID      "6e400003-b5a3-f393-e0a9-e50e24dcca9e"

static BLEServer bleServer;
static BLECharacteristic bleTx;
static volatile bool bleClientConnected = false;
static char bleCmdBuf[600];
static bool bleCmdPending = false;
static portMUX_TYPE bleCmdLock = portMUX_INITIALIZER_UNLOCKED;

static void bleSendReply() {
  if (!bleClientConnected) return;
  String rep = String(wsReply);
  rep.trim();
  bleTx.setValue(rep);
  bleTx.notify();
}

static void bleSetup() {
  const bool secured = blePasskey.length() == 6;
  if (!BLE.begin(secured ? "Pult Secure" : "ESP32-HID")) return;
  if (secured) {
    auto security = BLE.getSecurity();
    security.setStaticPassKey(blePasskey.toInt());
    security.setIOCapability(BLEIOCapability::DisplayOnly);
    security.setAuthenticationMode(true, true, true);
    if (clearBleBonds) {
      if (!security.deleteAllBonds()) {
        Console.println("[BLE] Could not clear bonds; pairing is disabled");
        return;
      }
      prefs.begin("access", false);
      prefs.remove("bleReset");
      prefs.end();
    }
  }
  BLE.setMTU(517);  // вместить JSON-ответ STATS в одно уведомление
  bleServer = BLE.createServer();
  bleServer.onConnect([](BLEServer &s, const BLEConnInfo &c) {
    bleClientConnected = true;
    Console.println("[BLE] client connected");
  });
  bleServer.onDisconnect([](BLEServer &s, const BLEConnInfo &c, uint8_t r) {
    bleClientConnected = false;
    releaseOnDisconnect = true;
    Console.println("[BLE] client disconnected");
    BLE.startAdvertising();
  });
  const BLEUUID serviceUuid(secured ? NUS_SECURE_UUID : NUS_SERVICE_UUID);
  BLEService svc = bleServer.createService(serviceUuid);
  BLECharacteristic rx = svc.createCharacteristic(
      BLEUUID("6e400002-b5a3-f393-e0a9-e50e24dcca9e"),
      BLEProperty::Write | BLEProperty::WriteNR,
      secured ? BLEPermission::WriteAuthenticated : BLEPermission::WriteOpen);
  rx.onWrite([](BLECharacteristic &chr, const BLEConnInfo &conn) {
    size_t len = 0;
    const uint8_t *d = chr.getValue(&len);
    if (!d || !len) return;
    String v((const char *)d, len);
    while (v.length() && (v[v.length()-1]=='\n' || v[v.length()-1]=='\r')) v.remove(v.length()-1);
    if (!v.length()) return;
    portENTER_CRITICAL(&bleCmdLock);
    if (!bleCmdPending) {
      strlcpy(bleCmdBuf, v.c_str(), sizeof(bleCmdBuf));
      bleCmdPending = true;
    }
    portEXIT_CRITICAL(&bleCmdLock);
  });
  bleTx = svc.createCharacteristic(
      BLEUUID("6e400003-b5a3-f393-e0a9-e50e24dcca9e"),
      BLEProperty::Read | BLEProperty::Notify,
      secured ? BLEPermission::ReadAuthenticated : BLEPermission::ReadOpen);
  if (!rx || !bleTx) {
    Console.println("[BLE] RX/TX creation failed");
    return;
  }
  if (!bleServer.start()) {
    Console.println("[BLE] GATT start failed");
    return;
  }
  BLEAdvertising adv = BLE.getAdvertising();
  adv.addServiceUUID(serviceUuid);
  adv.setScanResponse(true);
  adv.setInterval(100, 200);   // реже анонсы = меньше радиопомех для Wi-Fi
  BLE.startAdvertising();
  Console.println("[BLE] advertising as ESP32-HID");
}

// ---------------------------------------------------------------- UDP-маяк

static unsigned long lastBeaconMs = 0;
static void sendBeacon() {
  static char b[160];
  int n = snprintf(b, sizeof(b),
    "{\"type\":\"esp32-hid\",\"name\":\"ESP32-S3\",\"ip\":\"%s\",\"port\":%d}",
    WiFi.softAPIP().toString().c_str(), WS_PORT);
  const char *bcasts[] = {"255.255.255.255", "192.168.4.255"};
  for (int i = 0; i < 2; i++) {
    udp.beginPacket(IPAddress(bcasts[i]), UDP_PORT);
    udp.write((const uint8_t*)b, (size_t)n);
    udp.endPacket();
  }
}

// ---------------------------------------------------------------- main

// ---------------------------------------------------------------- сеть/NVS

static void loadNetConfig() {
  prefs.begin("net", true);
  String s = prefs.getString("ssid", DEF_SSID);
  String p = prefs.getString("pass", DEF_PASS);
  g_channel = prefs.getUChar("chan", 6);
  prefs.end();
  strlcpy(g_ssid, s.c_str(), sizeof(g_ssid));
  strlcpy(g_pass, p.c_str(), sizeof(g_pass));
}

static void saveNetConfig(const char *ssid, const char *pass, uint8_t chan) {
  prefs.begin("net", false);
  prefs.putString("ssid", ssid);
  prefs.putString("pass", pass);
  prefs.putUChar("chan", chan);
  prefs.end();
  strlcpy(g_ssid, ssid, sizeof(g_ssid));
  strlcpy(g_pass, pass, sizeof(g_pass));
  g_channel = chan;
}

static void applyAp() {
  WiFi.softAPdisconnect(true);
  delay(100);
  WiFi.softAP(g_ssid, g_pass, g_channel, 0, 4);
}

static String htmlEsc(const String &s) {
  String r = s;
  r.replace("&", "&amp;");
  r.replace("'", "&#39;");
  r.replace("<", "&lt;");
  r.replace(">", "&gt;");
  r.replace("\"", "&quot;");
  return r;
}

// HTTP API: GET /x?c=<cmd> или POST /x (text/plain body = команда)
static bool permitted(){
  if(!pinCode.length() || httpServer.authenticate("pult",pinCode.c_str()))return true;
  httpServer.requestAuthentication();return false;
}
#include "PhoneFiles.h"
static void handleX() {
  if(!permitted())return;
  String c;
  if (httpServer.method() == HTTP_GET) {httpServer.send(405,"text/plain","Use POST");return;}
  else if (httpServer.hasArg("plain")) c = httpServer.arg("plain");
  else c = httpServer.arg("body");
  if (!c.length()) { httpServer.send(400, "text/plain", "usage: /x?c=press+ctrl%2Bc"); return; }
  char buf[1200];
  strlcpy(buf, c.c_str(), sizeof(buf));
  replyClear();
  handleCommand(buf);
  httpServer.send(200, "text/plain; charset=utf-8", wsReply);
}

// Веб-пульт: http://192.168.4.1/remote — трекпад + кнопки в браузере
static const char REMOTE_HTML[] = R"rawliteral(<!doctype html><html><head>
<meta charset=utf-8><meta name=viewport content="width=device-width,initial-scale=1,user-scalable=no">
<title>PULT — веб-пульт</title><style>
*{box-sizing:border-box;margin:0}
body{background:#0d1420;color:#eef2f7;font-family:system-ui,sans-serif;display:flex;flex-direction:column;align-items:center;padding:10px}
h1{font-size:20px;color:#66eeaa;margin:6px 0 12px}
#pad{width:100%;max-width:560px;height:38vh;min-height:180px;background:#000;border:2px solid #2b3b46;border-radius:14px;touch-action:none;position:relative;display:flex;align-items:center;justify-content:center;color:#33404c;font-size:15px;user-select:none}
#pad:active{border-color:#66eeaa}
.grid{display:grid;grid-template-columns:repeat(4,1fr);gap:6px;width:100%;max-width:560px;margin-top:10px}
button{background:#1c2632;color:#eef2f7;border:1px solid #2b3b46;border-radius:10px;padding:12px 4px;font-size:14px;cursor:pointer}
button:active{background:#66eeaa;color:#0d1420}
input{width:100%;max-width:560px;margin-top:10px;padding:12px;border-radius:10px;border:1px solid #2b3b46;background:#121a24;color:#eef2f7;font-size:15px}
#log{width:100%;max-width:560px;min-height:30px;margin-top:8px;font-size:12px;color:#8fa8b8;white-space:pre-wrap}
.row{display:flex;gap:6px;width:100%;max-width:560px;margin-top:6px}
</style></head><body>
<h1>PULT · ESP32</h1>
<div id=pad>Трекпад — веди пальцем</div>
<div class=grid>
<button onclick="send('click l')">ЛКМ</button><button onclick="send('click r')">ПКМ</button><button onclick="send('click m')">СКМ</button><button onclick="send('dclick')">2×КЛИК</button>
<button onclick="send('scroll 4')">S↑</button><button onclick="send('scroll -4')">S↓</button><button onclick="send('press WIN+L')">WIN+L</button><button onclick="send('press ALT+TAB')">ALT+TAB</button>
<button onclick="send('press WIN+D')">WIN+D</button><button onclick="send('press CTRL+SHIFT+ESC')">ДИСП.ТК</button><button onclick="send('layout toggle')">РАСКЛАДКА</button><button onclick="send('panic')">PANIC</button>
</div>
<input id=txt placeholder="Текст для печати на ПК…">
<div class=row><button style="flex:1" onclick="send('type '+document.getElementById('txt').value)">ПЕЧАТЬ</button>
<button style="flex:1" onclick="send('typed '+document.getElementById('txt').value+' 12')">ПЛАВНО</button></div>
<div id=log></div>
<script>
var pad=document.getElementById('pad'),log=document.getElementById('log');
function send(c){fetch('/x',{method:'POST',headers:{'Content-Type':'text/plain'},body:c}).then(function(r){return r.text()}).then(function(t){log.textContent=t}).catch(function(){log.textContent='нет связи'})}
var lx=0,ly=0,ax=0,ay=0,last=0,downX=0,downY=0,downT=0;
pad.addEventListener('pointerdown',function(e){pad.setPointerCapture(e.pointerId);lx=e.clientX;ly=e.clientY;ax=0;ay=0;downX=e.clientX;downY=e.clientY;downT=Date.now()});
pad.addEventListener('pointermove',function(e){if(!e.buttons)return;ax+=e.clientX-lx;ay+=e.clientY-ly;lx=e.clientX;ly=e.clientY;var n=performance.now();if(n-last>40){send('move '+Math.round(ax*1.6)+' '+Math.round(ay*1.6));ax=0;ay=0;last=n}});
pad.addEventListener('pointerup',function(e){var d=Math.hypot(e.clientX-downX,e.clientY-downY);if(d<12&&Date.now()-downT<350)send('click l')});
</script></body></html>)rawliteral";

static bool hasOTA(){
    return esp_partition_find_first(ESP_PARTITION_TYPE_APP,ESP_PARTITION_SUBTYPE_APP_OTA_1,nullptr)!=nullptr;
}
static bool uploading=false,finished=false;
static void webSetup() {
  phoneFilesSetup();
  httpServer.on("/ota",HTTP_GET,[]{
    if(!permitted())return;
    if(!hasOTA()){httpServer.send(409,"text/plain","STORAGE: USB only");return;}
    if(!pinCode.length()){httpServer.send(403,"text/plain","Set USB PIN first");return;}
    httpServer.send(200,"text/html; charset=utf-8","<meta name=viewport content='width=device-width'><h2>ESP32-S3 OTA</h2>Выберите esp32_hid.ino.bin. Удерживайте BOOT при нажатии кнопки отправки и отпустите через секунду. Не нажимайте RESET.<form action=/ota method=post enctype=multipart/form-data><input required type=file name=image accept=.bin><button>Обновить</button></form>");
  });
  httpServer.on("/ota",HTTP_POST,[]{
    if(!hasOTA()){httpServer.send(409,"text/plain","STORAGE: USB only");return;}
    if(!pinCode.length()){httpServer.send(403,"text/plain","PIN required");return;}
    if(!permitted())return;
    bool ok=finished;finished=false;
    httpServer.send(ok?200:400,"text/plain",ok?"Updated. Restarting":"Failed. Check BOOT and image");
    if(ok){delay(800);ESP.restart();}
  },[]{
    auto &u=httpServer.upload();
    esp_task_wdt_reset();
    if(u.status==UPLOAD_FILE_START){
      finished=false;
      uploading=hasOTA() && pinCode.length() && httpServer.authenticate("pult",pinCode.c_str()) && digitalRead(0)==LOW && u.filename.endsWith(".bin") && Update.begin(UPDATE_SIZE_UNKNOWN);
    }else if(uploading){
      if(u.status==UPLOAD_FILE_WRITE && Update.write(u.buf,u.currentSize)==u.currentSize)return;
      if(u.status==UPLOAD_FILE_END)finished=Update.end(true);
      else Update.abort();
      uploading=false;
    }
  });
  httpServer.on("/", HTTP_GET, [] {
    if(!permitted())return;
    String h = "<!doctype html><meta name=viewport content='width=device-width'>"
      "<title>ESP32-HID</title><body style='font-family:sans-serif;background:#111;color:#ddd;max-width:420px;margin:24px auto'>"
      "<h2>ESP32-HID 5.0.0</h2><p><a style='color:#8cf' href=/remote>Пульт</a> · <a style='color:#8cf' href=/ota>OTA</a> · <a style='color:#8cf' href=/files>Files</a></p>"
      "<form method=POST action=/save>"
      "SSID:<br><input name=ssid value='" + htmlEsc(g_ssid) + "' style='width:100%;padding:8px'><br><br>"
      "Пароль (мин. 8):<br><input name=pass type=password required style='width:100%;padding:8px'><br><br>"
      "Канал (1-13):<br><input name=chan type=number value='" + String(g_channel) + "' min=1 max=13 style='width:100%;padding:8px'><br><br>"
      "<button style='padding:10px 20px'>Сохранить и перезапустить AP</button></form>"
      "<p style='color:#888'>После сохранения телефон отключится от старой сети — подключись к новой.</p>"
      "<p><a style='color:#8cf' href=/stats>Статус</a> · <a style='color:#8cf' href=/remote>Веб-пульт</a></p></body>";
    httpServer.send(200, "text/html; charset=utf-8", h);
  });
  httpServer.on("/stats", HTTP_GET, [] {
    if(!permitted())return;
    String j = "{\"ssid\":\"" + htmlEsc(g_ssid) + "\",\"ip\":\"" + WiFi.softAPIP().toString()
      + "\",\"channel\":" + String(WiFi.channel()) + ",\"stations\":" + String(WiFi.softAPgetStationNum())
      + ",\"uptime_ms\":" + String(millis()) + ",\"heap\":" + String(ESP.getFreeHeap()) + "}";
    httpServer.send(200, "application/json", j);
  });
  httpServer.on("/x", HTTP_GET, handleX);
  httpServer.on("/x", HTTP_POST, handleX);
  httpServer.on("/remote", HTTP_GET, [] {
    if(!permitted())return;
    httpServer.send(200, "text/html; charset=utf-8", REMOTE_HTML);
  });
  httpServer.on("/save", HTTP_POST, [] {
    if(!permitted())return;
    String s = httpServer.arg("ssid"), p = httpServer.arg("pass"), c = httpServer.arg("chan");
    if (s.length() < 1 || s.length() > 32) { httpServer.send(400, "text/plain", "bad ssid"); return; }
    if (p.length() < 8 || p.length() > 64) { httpServer.send(400, "text/plain", "bad pass"); return; }
    int ch = c.toInt();
    if (ch < 1 || ch > 13) ch = 6;
    saveNetConfig(s.c_str(), p.c_str(), (uint8_t)ch);
    httpServer.send(200, "text/plain; charset=utf-8",
      "saved. AP restarting - reconnect to new network");
    delay(300);
    applyAp();
  });
  httpServer.begin();
  Console.println("[HTTP] config on :80");
}

static void sdSetup() {
  SPI.begin(SD_SCK, SD_MISO, SD_MOSI, SD_CS);
  sdReady = SD.begin(SD_CS, SPI, 4000000);
  Console.printf("[SD] %s\n", sdReady ? "OK" : "not found");
}

void setup() {
  Serial0.begin(115200);
  uint8_t digest[32];
  if(esp_partition_get_sha256(esp_ota_get_running_partition(),digest)==ESP_OK){
    for(int i=0;i<32;i++)snprintf(imageHash+i*2,3,"%02x",digest[i]);
  }
  Serial0.println("[PULT 5.0.0] setup");
  Console.begin(115200);
  Console.setTxTimeoutMs(50);   // echo не должен вешать loop, если хост не читает порт
  pinMode(0, INPUT_PULLUP);
  prefs.begin("access",false);
  externalDisk=prefs.getBool("sdDisk",false);
  rgbEnabled=prefs.getBool("rgb",false);
  pinCode=prefs.getString("pin","");
  blePasskey=prefs.getString("bleKey","");
  clearBleBonds=prefs.getBool("bleReset",false);
  prefs.end();
  sdSetup();
  driveStart();
  Game.begin();
  Keyboard.begin();
  Mouse.begin();
  Consumer.begin();
  USB.firmwareVersion(0x0410);
  USB.productName("Pult ESP32 5.0.0");
  USB.begin();
  Serial0.println("[PULT 5.0.0] USB report protocol configured");

  // watchdog: если loop зависнет больше 15 сек — автоматический рестарт
  esp_task_wdt_config_t wdt_cfg = {};
  wdt_cfg.timeout_ms = 15000;
  wdt_cfg.idle_core_mask = 0;
  wdt_cfg.trigger_panic = true;
  if(esp_task_wdt_init(&wdt_cfg)==ESP_ERR_INVALID_STATE)esp_task_wdt_reconfigure(&wdt_cfg);
  esp_task_wdt_add(NULL);

  loadNetConfig();
  // восстановить время для AT-расписания
  {
    prefs.begin("sys", true);
    long ep = prefs.getLong("epoch", 0);
    prefs.end();
    if (ep > 1000000000) { time_t t = (time_t)ep; time(&t); }
  }
  bool apStarted = WiFi.mode(WIFI_AP) && WiFi.softAP(g_ssid, g_pass, g_channel, 0, 4);
  if (!apStarted) {
    strlcpy(g_ssid, DEF_SSID, sizeof(g_ssid));
    strlcpy(g_pass, DEF_PASS, sizeof(g_pass));
    g_channel = 6;
    apStarted = WiFi.mode(WIFI_AP) && WiFi.softAP(g_ssid, g_pass, g_channel, 0, 4);
  }
  Console.printf("[Wi-Fi] %s: %s (%s)\n", apStarted ? "AP ready" : "AP failed",
                g_ssid, WiFi.softAPIP().toString().c_str());
  esp_wifi_set_ps(WIFI_PS_NONE);
  udp.begin(UDP_PORT);
  webSocket.begin();
  webSocket.onEvent(webSocketEvent);
  if (!pinCode.length() || blePasskey.length() == 6) bleSetup();
  webSetup();


  delay(200);
  Console.println();
  Console.println("=== ESP32 HID AP ===");
  Console.print("SSID: "); Console.println(g_ssid);
  Console.print("CH:   "); Console.println(g_channel);
  Console.print("IP:   "); Console.println(WiFi.softAPIP().toString());
  Console.println("WS :8765 | HTTP :80 | UDP :8767 | BLE ESP32-HID");
}

// ---------------------------------------------------------------- serial
// Те же команды, что и по BLE/WS — отладка по USB-кабелю (115200).

static char serBuf[1200];
static size_t serLen = 0;

// Проверка AT-расписания раз в минуту
static int lastSchedMin = -1;
static void checkSchedule() {
  time_t t = time(nullptr);
  if (t < 1000000000) return;
  struct tm *tmv = localtime(&t);
  int mm = tmv->tm_hour * 60 + tmv->tm_min;
  if (mm == lastSchedMin) return;
  lastSchedMin = mm;
  char hm[6];
  snprintf(hm, sizeof(hm), "%02d:%02d", tmv->tm_hour, tmv->tm_min);
  prefs.begin("sched", true);
  for (int i = 0; i < 4; i++) {
    String s = prefs.getString(("s" + String(i)).c_str(), "");
    if (s.length() >= 8 && s.substring(0, 5) == hm && s[5] == ' ') {
      String cmdpart = s.substring(6);
      char buf[300];
      strlcpy(buf, cmdpart.c_str(), sizeof(buf));
      Console.printf("[AT] %s -> %s\n", hm, buf);
      replyClear();
      handleCommand(buf);
    }
  }
  prefs.end();
}

void loop() {
  esp_task_wdt_reset();
  webSocket.loop();
  if(releaseOnDisconnect.exchange(false)){
    Keyboard.releaseAll();
    Consumer.release();
    Mouse.release(MOUSE_ALL);
    if(gameLive) neutral();
  }
  if (gameLive && PultPolicy::releaseDue(millis() - gameTime, releasePending)) neutral();
  Mouse.syncIfReady();
  if (Mouse.isPressed(MOUSE_ALL) && PultPolicy::pointerExpired(millis() - lastPointerInput)) Mouse.release(MOUSE_ALL);
  httpServer.handleClient();
  checkSchedule();

  while (Console.available()) {
    char c = (char)Console.read();
    serEcho = true;   // по USB кто-то пишет — включаем echo ответов
    if (c == '\n') {
      serBuf[serLen] = 0;
      serLen = 0;
      if (serBuf[0]) {
        replyClear();
        if(!strcmp(serBuf,"DISK SD")||!strcmp(serBuf,"DISK INTERNAL")){
          prefs.begin("access",false);prefs.putBool("sdDisk",!strcmp(serBuf,"DISK SD"));prefs.end();
          Console.println("Disk mode saved. Eject and reconnect.");
        }else if(!strcmp(serBuf,"RGB ON")||!strcmp(serBuf,"RGB OFF")){
          rgbEnabled=!strcmp(serBuf,"RGB ON");
          prefs.begin("access",false);prefs.putBool("rgb",rgbEnabled);prefs.end();
          rgbLedWrite(48,0,0,0);Console.println("RGB saved");
        }else if(!strcmp(serBuf,"BLE PAIR") || !strcmp(serBuf,"BLE OFF")){
          const bool pair = !strcmp(serBuf,"BLE PAIR");
          if (pair && !pinCode.length()) {
            Console.println("Set a Wi-Fi PIN first");
          } else {
            char passkey[7];
            snprintf(passkey, sizeof(passkey), "%06lu", (unsigned long)(esp_random() % 1000000));
            prefs.begin("access", false);
            if (pair) {
              prefs.putBool("bleReset", true);
              prefs.putString("bleKey", passkey);
            } else prefs.remove("bleKey");
            prefs.end();
            if (pair) Console.printf("Pairing code: %s\n", passkey);
            else Console.println("Secure Bluetooth disabled");
            delay(600);ESP.restart();
          }
        }else if(!strncmp(serBuf,"PIN ",4)){
          String next=serBuf+4;
          if(next=="OFF") next="";
          if(!next.length() || (next.length()==8 && strspn(next.c_str(),"0123456789")==8)){
            prefs.begin("access",false);
            prefs.putString("pin",next);
            if(!next.length()) prefs.remove("bleKey");
            prefs.end();
            Console.println("PIN saved");delay(250);ESP.restart();
          }else Console.println("Invalid PIN");
        }else handleCommand(serBuf);   // out() сам печатает ответ в Serial
      }
    } else if (c != '\r' && serLen < sizeof(serBuf) - 1) {
      serBuf[serLen++] = c;
    }
  }

  char bleCommand[sizeof(bleCmdBuf)];
  portENTER_CRITICAL(&bleCmdLock);
  const bool received = bleCmdPending;
  if (received) {
    strlcpy(bleCommand, bleCmdBuf, sizeof(bleCommand));
    bleCmdPending = false;
  }
  portEXIT_CRITICAL(&bleCmdLock);
  if (received) {
    replyClear();
    handleCommand(bleCommand);
    bleSendReply();
  }
  if (millis() - lastBeaconMs > 1000) {
    lastBeaconMs = millis();
    sendBeacon();
    if(rgbEnabled){
      bool connected=webSocket.connectedClients()||bleClientConnected;
      rgbLedWrite(48,USB?0:14,USB&&connected?14:0,USB&&!connected?14:0);
    }
  }
}
