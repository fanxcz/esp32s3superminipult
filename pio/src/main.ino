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
#include "USBHIDKeyboard.h"
#include "USBHIDMouse.h"
#include "USBHIDConsumerControl.h"
#include <WiFi.h>
#include <WiFiUdp.h>
#include <WebSocketsServer.h>
#include <BLE.h>
#include "esp_wifi.h"
#include "esp_task_wdt.h"

static const char *AP_SSID = "ESP32-HID-AP";
static const char *AP_PASS = "12345678";
static const uint16_t WS_PORT = 8765;
static const uint16_t UDP_PORT = 8767;

USBHIDKeyboard Keyboard;
USBHIDMouse Mouse;
USBHIDConsumerControl Consumer;
WebSocketsServer webSocket = WebSocketsServer(WS_PORT);
WiFiUDP udp;

static char wsReply[2048];
static size_t wsReplyLen = 0;

// ---------------------------------------------------------------- утилиты

static void out(const char *s) {
  size_t n = strlen(s);
  if (wsReplyLen + n < sizeof(wsReply) - 1) {
    memcpy(wsReply + wsReplyLen, s, n);
    wsReplyLen += n;
    wsReply[wsReplyLen] = 0;
  }
  if (Serial) Serial.print(s);
}
static void outln(const char *s) { out(s); out("\n"); }
static void replyClear() { wsReply[0] = 0; wsReplyLen = 0; }

static String jesc(const String &s) {
  String r;
  r.reserve(s.length() + 16);
  for (size_t i = 0; i < s.length(); i++) {
    char c = s[i];
    if (c == '"') r += "\\\"";
    else if (c == '\\') r += "\\\\";
    else if (c == '\n') r += "\\n";
    else if (c == '\r') r += "\\r";
    else if (c == '\t') r += "\\t";
    else if ((unsigned char)c < 0x20) { r += "\\u00"; if (c < 16) r += '0'; r += String(c, HEX); }
    else r += c;
  }
  return r;
}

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

static void moveMouse(int dx, int dy) {
  while (dx != 0 || dy != 0) {
    int8_t sx = (int8_t)constrain(dx, -127, 127);
    int8_t sy = (int8_t)constrain(dy, -127, 127);
    Mouse.move(sx, sy, 0);
    dx -= sx;
    dy -= sy;
    delay(1);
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

static bool parseCombo(char *combo, uint8_t *codes, int maxCount, int &count) {
  count = 0;
  char *tok = strtok(combo, "+");
  while (tok && count < maxCount) {
    while (*tok == ' ') tok++;
    uint8_t code; bool isMod;
    if (keyByName(String(tok), code, isMod)) codes[count++] = code;
    else { out("unknown key: "); outln(tok); return false; }
    tok = strtok(nullptr, "+");
  }
  return count > 0;
}

static void pressCombo(char *combo) {
  uint8_t codes[10]; int count = 0;
  if (!parseCombo(combo, codes, 10, count)) return;
  for (int i=0;i<count-1;i++) Keyboard.press(codes[i]);
  delay(10);
  Keyboard.press(codes[count-1]);
  delay(10);
  Keyboard.release(codes[count-1]);
  for (int i=count-2;i>=0;i--) Keyboard.release(codes[i]);
  outln("ok");
}

static void holdCombo(char *combo, bool down) {
  uint8_t codes[10]; int count = 0;
  if (!parseCombo(combo, codes, 10, count)) return;
  if (down) for (int i=0;i<count;i++) Keyboard.press(codes[i]);
  else      for (int i=count-1;i>=0;i--) Keyboard.release(codes[i]);
  outln("ok");
}

static uint8_t mouseButton(const char *name) {
  if (!name) return MOUSE_LEFT;
  String n(name); n.toUpperCase();
  if (n=="R"||n=="RIGHT") return MOUSE_RIGHT;
  if (n=="M"||n=="MIDDLE") return MOUSE_MIDDLE;
  return MOUSE_LEFT;
}

// ---------------------------------------------------------------- команды

static void handleCommand(char *line) {
  while (*line==' '||*line=='\t') line++;
  size_t l = strlen(line);
  while (l>0 && (line[l-1]=='\r'||line[l-1]==' '||line[l-1]=='\t')) line[--l]=0;
  if (!l) return;
  char *arg = strchr(line, ' ');
  if (arg) { *arg++=0; while (*arg==' ') arg++; }
  String cmd(line); cmd.toUpperCase();

  if      (cmd=="PING") outln("pong");
  else if (cmd=="HELP") outln("ping|type|typed|press|keydown|keyup|release|move|move_smooth|click|dclick|down|up|scroll|drag|volup|voldown|mute|lock|desktop|taskmgr|alt_tab|paste|open|panic|status");
  else if (cmd=="TYPE") { if (arg) { typeText(arg); outln("ok"); } else outln("usage: type <text>"); }
  else if (cmd=="TYPED") {
    if (!arg) { outln("usage: typed <text> [delay]"); return; }
    char *sp = strchr(arg, ' ');
    int delayMs = 12;
    if (sp) { *sp++=0; delayMs = constrain(atoi(sp),0,200); }
    String text = toAscii(String(arg));
    for (size_t i=0;i<text.length();i++) {
      char buf[2] = {text[i],0};
      typeText(buf);
      delay(delayMs);
    }
    outln("ok");
  }
  else if (cmd=="PRESS"||cmd=="KEY") { if (arg) pressCombo(arg); else outln("usage: press CTRL+C"); }
  else if (cmd=="KEYDOWN"||cmd=="HOLD") { if (arg) holdCombo(arg,true); else outln("usage: keydown CTRL"); }
  else if (cmd=="KEYUP") { if (arg) holdCombo(arg,false); else outln("usage: keyup CTRL"); }
  else if (cmd=="RELEASE") { Keyboard.releaseAll(); outln("ok"); }
  else if (cmd=="MOVE") {
    int dx=0,dy=0;
    if (arg && sscanf(arg,"%d %d",&dx,&dy)==2) { moveMouse(dx,dy); outln("ok"); }
    else outln("usage: move <dx> <dy>");
  }
  else if (cmd=="MOVE_SMOOTH") {
    int dx=0,dy=0,steps=10;
    if (arg && sscanf(arg,"%d %d %d",&dx,&dy,&steps)==3) {
      steps = constrain(steps,1,100);
      for (int i=0;i<steps;i++) { moveMouse(dx/steps,dy/steps); delay(12); }
      outln("ok");
    } else outln("usage: move_smooth <dx> <dy> <steps>");
  }
  else if (cmd=="CLICK") { Mouse.click(mouseButton(arg)); outln("ok"); }
  else if (cmd=="DCLICK") { Mouse.click(mouseButton(arg)); delay(40); Mouse.click(mouseButton(arg)); outln("ok"); }
  else if (cmd=="DOWN") { Mouse.press(mouseButton(arg)); outln("ok"); }
  else if (cmd=="UP") { Mouse.release(mouseButton(arg)); outln("ok"); }
  else if (cmd=="SCROLL") { Mouse.move(0,0,(int8_t)constrain(arg?atoi(arg):0,-127,127)); outln("ok"); }
  else if (cmd=="DRAG") {
    int dx=0,dy=0; char btn[8]={0};
    if (arg && sscanf(arg,"%d %d %7s",&dx,&dy,btn)==3) {
      Mouse.press(mouseButton(btn));
      for (int i=0;i<12;i++) { moveMouse(dx/12,dy/12); delay(12); }
      Mouse.release(mouseButton(btn));
      outln("ok");
    } else outln("usage: drag <dx> <dy> [l|r|m]");
  }
  else if (cmd=="PANIC") {
    Keyboard.releaseAll();
    Mouse.release(MOUSE_LEFT|MOUSE_RIGHT|MOUSE_MIDDLE);
    outln("ok");
  }
  else if (cmd=="STATUS") {
    out("ssid="); out(AP_SSID); out(" ip=");
    outln(WiFi.softAPIP().toString().c_str());
    out("stations="); outln(String(WiFi.softAPgetStationNum()).c_str());
  }
  else if (cmd=="VOLUP") { tapConsumer(CONSUMER_CONTROL_VOLUME_INCREMENT); outln("ok"); }
  else if (cmd=="VOLDOWN") { tapConsumer(CONSUMER_CONTROL_VOLUME_DECREMENT); outln("ok"); }
  else if (cmd=="MUTE") { tapConsumer(CONSUMER_CONTROL_MUTE); outln("ok"); }
  else if (cmd=="PLAY"||cmd=="PLAYPAUSE") { tapConsumer(CONSUMER_CONTROL_PLAY_PAUSE); outln("ok"); }
  else if (cmd=="PAUSE") { tapConsumer(CONSUMER_CONTROL_PLAY_PAUSE); outln("ok"); }
  else if (cmd=="NEXT") { tapConsumer(CONSUMER_CONTROL_SCAN_NEXT); outln("ok"); }
  else if (cmd=="PREV") { tapConsumer(CONSUMER_CONTROL_SCAN_PREVIOUS); outln("ok"); }
  else if (cmd=="STOPMEDIA") { tapConsumer(CONSUMER_CONTROL_STOP); outln("ok"); }
  else if (cmd=="BRIGHTNESS_UP") { tapConsumer(CONSUMER_CONTROL_BRIGHTNESS_INCREMENT); outln("ok"); }
  else if (cmd=="BRIGHTNESS_DOWN") { tapConsumer(CONSUMER_CONTROL_BRIGHTNESS_DECREMENT); outln("ok"); }
  else if (cmd=="STATS") {
    String j = "{\"uptime_ms\":" + String(millis());
    j += ",\"free_heap\":" + String(ESP.getFreeHeap());
    j += ",\"min_heap\":" + String(ESP.getMinFreeHeap());
    j += ",\"temp_c\":" + String(temperatureRead(), 1);
    j += ",\"clients\":" + String(webSocket.connectedClients());
    j += ",\"channel\":" + String(WiFi.channel());
    j += ",\"stations\":" + String(WiFi.softAPgetStationNum());
    j += ",\"ip\":\"" + WiFi.softAPIP().toString() + "\"}";
    outln(j.c_str());
  }
  else if (cmd=="LOCK") { pressCombo("WIN+L"); }
  else if (cmd=="DESKTOP") { pressCombo("WIN+D"); }
  else if (cmd=="TASKMGR") { pressCombo("CTRL+SHIFT+ESC"); }
  else if (cmd=="ALT_TAB") { pressCombo("ALT+TAB"); }
  else if (cmd=="PASTE") { pressCombo("CTRL+V"); outln("ok"); }
  else if (cmd=="OPEN") {
    if (arg) {
      pressCombo("WIN+R"); delay(350);
      typeText(arg); delay(250);
      pressCombo("ENTER");
    } else outln("usage: open <url|program>");
  }
  else if (cmd=="RESTART" || cmd=="REBOOT") {
    outln("reboot...");
    delay(200);
    ESP.restart();
  }
  else { out("unknown: "); outln(line); }
}

// ---------------------------------------------------------------- JSON

static String readJString(const String &s, int &pos) {
  String r;
  while (pos < (int)s.length() && s[pos] != '"') pos++;
  if (pos >= (int)s.length()) return r;
  pos++;
  while (pos < (int)s.length()) {
    char c = s[pos++];
    if (c == '"') break;
    if (c == '\\' && pos < (int)s.length()) {
      char e = s[pos++];
      if (e=='n') r+='\n'; else if (e=='t') r+='\t'; else if (e=='r') r+='\r'; else r+=e;
    } else r += c;
  }
  return r;
}

static bool jsonGetString(const String &s, const char *key, String &out) {
  String pat = String("\"") + key + "\"";
  int i = s.indexOf(pat);
  if (i < 0) return false;
  i = s.indexOf(':', i + pat.length());
  if (i < 0) return false;
  i++;
  out = readJString(s, i);
  return true;
}

static String jsonGetNumber(const String &s, const char *key) {
  String pat = String("\"") + key + "\"";
  int i = s.indexOf(pat);
  if (i < 0) return "0";
  i = s.indexOf(':', i + pat.length());
  if (i < 0) return "0";
  i++;
  while (i < (int)s.length() && isspace((unsigned char)s[i])) i++;
  String r;
  while (i < (int)s.length() && (isdigit((unsigned char)s[i])||s[i]=='-')) r += s[i++];
  return r.length() ? r : "0";
}

static int jsonGetArgs(const String &s, String args[], int maxArgs) {
  int i = s.indexOf("\"args\"");
  if (i < 0) return 0;
  i = s.indexOf('[', i);
  if (i < 0) return 0;
  i++;
  int n = 0;
  while (i < (int)s.length() && n < maxArgs) {
    if (s[i] == ']') break;
    if (s[i] == '"') args[n++] = readJString(s, i);
    else i++;
  }
  return n;
}

// ---------------------------------------------------------------- WS

static void webSocketEvent(uint8_t num, WStype_t type, uint8_t *payload, size_t length) {
  switch (type) {
    case WStype_CONNECTED:
      webSocket.sendTXT(num, "{\"event\":\"hello\",\"ssid\":\"" + String(AP_SSID) + "\"}");
      break;
    case WStype_TEXT: {
      String msg;
      msg.reserve(length + 1);
      for (size_t i=0;i<length;i++) msg += (char)payload[i];

      String event;
      if (jsonGetString(msg, "event", event)) {
        if (event == "ping") {
          webSocket.sendTXT(num, "{\"event\":\"pong\",\"ts\":" + jsonGetNumber(msg, "ts") + "}");
          return;
        }
        if (event == "pong") return;
      }

      String cmd;
      if (!jsonGetString(msg, "cmd", cmd)) return;
      String id = jsonGetNumber(msg, "id");
      String args[8];
      int n = jsonGetArgs(msg, args, 8);
      char line[600] = {0};
      strlcpy(line, cmd.c_str(), sizeof(line));
      for (int i=0;i<n;i++) {
        strlcat(line, " ", sizeof(line));
        strlcat(line, args[i].c_str(), sizeof(line));
      }
      replyClear();
      handleCommand(line);
      String rep = String(wsReply);
      rep.trim();
      webSocket.sendTXT(num, "{\"id\":" + id + ",\"ok\":true,\"reply\":\"" + jesc(rep) + "\"}");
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
#define NUS_RX_UUID      "6e400002-b5a3-f393-e0a9-e50e24dcca9e"
#define NUS_TX_UUID      "6e400003-b5a3-f393-e0a9-e50e24dcca9e"

static BLEServer bleServer;
static BLECharacteristic bleTx;
static volatile bool bleClientConnected = false;
static char bleCmdBuf[600];
static volatile bool bleCmdPending = false;

static void bleSendReply() {
  if (!bleClientConnected) return;
  String rep = String(wsReply);
  rep.trim();
  bleTx.setValue(rep);
  bleTx.notify();
}

static void bleSetup() {
  BLE.begin("ESP32-HID");
  bleServer = BLE.createServer();
  bleServer.onConnect([](BLEServer &s, const BLEConnInfo &c) {
    bleClientConnected = true;
    Serial.println("[BLE] client connected");
  });
  bleServer.onDisconnect([](BLEServer &s, const BLEConnInfo &c, uint8_t r) {
    bleClientConnected = false;
    Serial.println("[BLE] client disconnected");
  });
  BLEService svc = bleServer.createService(BLEUUID("6e400001-b5a3-f393-e0a9-e50e24dcca9e"));
  BLECharacteristic rx = svc.createCharacteristic(
      BLEUUID("6e400002-b5a3-f393-e0a9-e50e24dcca9e"),
      BLEProperty::Write | BLEProperty::WriteNR,
      BLEPermission::WriteOpen);
  rx.onWrite([](BLECharacteristic &chr, const BLEConnInfo &conn) {
    size_t len = 0;
    const uint8_t *d = chr.getValue(&len);
    if (!d || !len) return;
    String v((const char *)d, len);
    while (v.length() && (v[v.length()-1]=='\n' || v[v.length()-1]=='\r')) v.remove(v.length()-1);
    if (!v.length() || bleCmdPending) return;
    strlcpy(bleCmdBuf, v.c_str(), sizeof(bleCmdBuf));
    bleCmdPending = true;
  });
  bleTx = svc.createCharacteristic(
      BLEUUID("6e400003-b5a3-f393-e0a9-e50e24dcca9e"),
      BLEProperty::Notify, BLEPermission::ReadOpen);
  bleServer.start();
  BLEAdvertising adv = BLE.getAdvertising();
  adv.addServiceUUID(BLEUUID("6e400001-b5a3-f393-e0a9-e50e24dcca9e"));
  adv.setScanResponse(true);
  BLE.startAdvertising();
  Serial.println("[BLE] advertising as ESP32-HID");
}

// ---------------------------------------------------------------- UDP-маяк

static unsigned long lastBeaconMs = 0;
static void sendBeacon() {
  String j = "{\"type\":\"esp32-hid\",\"name\":\"ESP32-S3\",\"ip\":\"";
  j += WiFi.softAPIP().toString() + "\",\"port\":" + String(WS_PORT) + "}";
  const char *bcasts[] = {"255.255.255.255", "192.168.4.255"};
  for (int i = 0; i < 2; i++) {
    udp.beginPacket(IPAddress(bcasts[i]), UDP_PORT);
    udp.write((const uint8_t*)j.c_str(), j.length());
    udp.endPacket();
  }
}

// ---------------------------------------------------------------- main

void setup() {
  Serial.begin(115200);
  Keyboard.begin();
  Mouse.begin();
  Consumer.begin();
  USB.begin();

  // watchdog: если loop зависнет больше 15 сек — автоматический рестарт
  esp_task_wdt_config_t wdt_cfg = {};
  wdt_cfg.timeout_ms = 15000;
  wdt_cfg.idle_core_mask = 0;
  wdt_cfg.trigger_panic = true;
  esp_task_wdt_init(&wdt_cfg);
  esp_task_wdt_add(NULL);

  WiFi.mode(WIFI_AP);
  WiFi.softAP(AP_SSID, AP_PASS, 6, 0, 4);   // канал 6 — менее забит, чем 1
  esp_wifi_set_ps(WIFI_PS_NONE);            // без power-save: стабильнее связь
  udp.begin(UDP_PORT);
  webSocket.begin();
  webSocket.onEvent(webSocketEvent);
  bleSetup();

  delay(200);
  Serial.println();
  Serial.println("=== ESP32 HID AP ===");
  Serial.print("SSID: "); Serial.println(AP_SSID);
  Serial.print("PASS: "); Serial.println(AP_PASS);
  Serial.print("IP:   "); Serial.println(WiFi.softAPIP().toString());
  Serial.println("WS :8765 | UDP beacon :8767");
}

// ---------------------------------------------------------------- serial
// Те же команды, что и по BLE/WS — отладка по USB-кабелю (115200).

static char serBuf[600];
static size_t serLen = 0;

void loop() {
  esp_task_wdt_reset();
  webSocket.loop();

  while (Serial.available()) {
    char c = (char)Serial.read();
    if (c == '\n') {
      serBuf[serLen] = 0;
      serLen = 0;
      if (serBuf[0]) {
        replyClear();
        handleCommand(serBuf);   // out() сам печатает ответ в Serial
      }
    } else if (c != '\r' && serLen < sizeof(serBuf) - 1) {
      serBuf[serLen++] = c;
    }
  }

  if (bleCmdPending) {
    bleCmdPending = false;
    Serial.print("[BLE] > "); Serial.println(bleCmdBuf);
    replyClear();
    handleCommand(bleCmdBuf);
    bleSendReply();
  }
  if (millis() - lastBeaconMs > 1000) {
    lastBeaconMs = millis();
    sendBeacon();
  }
}
