/*
 * cmd.c — обработчик команд PULT (порт протокола из Arduino-версии).
 * Тот же текстовый формат: "press CTRL+C", "move 10 5", "type текст" ...
 */
#include <string.h>
#include <strings.h>
#include <stdlib.h>
#include <ctype.h>
#include <stdio.h>
#include <time.h>
#include <sys/time.h>

#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "esp_log.h"
#include "esp_system.h"
#include "esp_heap_caps.h"
#include "esp_wifi.h"
#include "esp_timer.h"
#include "nvs.h"
#include "nvs_flash.h"
#include "esp_mac.h"
#include "driver/temperature_sensor.h"

#include "hid.h"

void cmd_handle(char *line);

static const char *TAG = "cmd";

/************* ответ команды (reply buffer) *************/

static char reply[2048];
static size_t reply_len;

const char *cmd_reply(void) { return reply; }
void cmd_reply_clear(void) { reply[0] = 0; reply_len = 0; }

static void out(const char *s)
{
    size_t n = strlen(s);
    if (reply_len + n < sizeof(reply) - 1) {
        memcpy(reply + reply_len, s, n);
        reply_len += n;
        reply[reply_len] = 0;
    }
}
static void outln(const char *s) { out(s); out("\n"); }
static void outi(long v) { char b[24]; snprintf(b, sizeof(b), "%ld", v); out(b); }

/************* NVS helpers *************/

static nvs_handle_t nvs_open_rw(const char *ns)
{
    nvs_handle_t h;
    if (nvs_open(ns, NVS_READWRITE, &h) != ESP_OK) return 0;
    return h;
}
static nvs_handle_t nvs_open_ro(const char *ns)
{
    nvs_handle_t h;
    if (nvs_open(ns, NVS_READONLY, &h) != ESP_OK) return 0;
    return h;
}

/************* время (для AT-расписания) *************/

static int64_t time_base_us;      // esp_timer при последнем settime
static long   time_epoch;         // unix epoch в момент settime
static char   tz_env[16] = "UTC-3";

static long now_sec(void)
{
    if (time_epoch <= 0) return 0;
    return time_epoch + (long)((esp_timer_get_time() - time_base_us) / 1000000LL);
}

void cmd_set_time(long epoch, int tz_hours)
{
    time_epoch = epoch;
    time_base_us = esp_timer_get_time();
    snprintf(tz_env, sizeof(tz_env), "UTC%c%d", tz_hours >= 0 ? '-' : '+', abs(tz_hours));
    setenv("TZ", tz_env, 1);
    tzset();
    nvs_handle_t h = nvs_open_rw("sys");
    if (h) { nvs_set_i32(h, "epoch", (int32_t)epoch); nvs_commit(h); nvs_close(h); }
}

void cmd_restore_time(void)
{
    nvs_handle_t h = nvs_open_ro("sys");
    if (!h) return;
    int32_t ep = 0;
    if (nvs_get_i32(h, "epoch", &ep) == ESP_OK && ep > 1000000000) {
        cmd_set_time(ep, 3);
    }
    nvs_close(h);
}

/************* клавиатура: имя -> HID usage *************/

// возвращает HID usage (0x04..0x65, 0xE0..0xE7) или -1
static int key_usage(const char *raw)
{
    char n[24];
    size_t i = 0;
    for (; raw[i] && i < sizeof(n) - 1; i++) n[i] = (char)toupper((unsigned char)raw[i]);
    n[i] = 0;

    if (!strcmp(n,"CTRL")||!strcmp(n,"CONTROL")) return 0xE0;
    if (!strcmp(n,"SHIFT"))   return 0xE1;
    if (!strcmp(n,"ALT"))     return 0xE2;
    if (!strcmp(n,"GUI")||!strcmp(n,"WIN")||!strcmp(n,"CMD")||!strcmp(n,"META")||!strcmp(n,"SUPER")) return 0xE3;
    if (!strcmp(n,"RCtrl")||!strcmp(n,"RCTRL")) return 0xE4;
    if (!strcmp(n,"RSHIFT"))  return 0xE5;
    if (!strcmp(n,"RALT")||!strcmp(n,"ALTGR")) return 0xE6;
    if (!strcmp(n,"RGUI")||!strcmp(n,"RWIN")) return 0xE7;
    if (!strcmp(n,"ENTER")||!strcmp(n,"RETURN")) return 0x28;
    if (!strcmp(n,"ESC")||!strcmp(n,"ESCAPE"))   return 0x29;
    if (!strcmp(n,"TAB"))     return 0x2B;
    if (!strcmp(n,"SPACE"))   return 0x2C;
    if (!strcmp(n,"BACKSPACE")||!strcmp(n,"BKSP")) return 0x2A;
    if (!strcmp(n,"DELETE")||!strcmp(n,"DEL"))   return 0x4C;
    if (!strcmp(n,"INSERT")||!strcmp(n,"INS"))   return 0x49;
    if (!strcmp(n,"HOME"))    return 0x4A;
    if (!strcmp(n,"END"))     return 0x4D;
    if (!strcmp(n,"PAGEUP")||!strcmp(n,"PGUP"))  return 0x4B;
    if (!strcmp(n,"PAGEDOWN")||!strcmp(n,"PGDN")) return 0x4E;
    if (!strcmp(n,"UP"))      return 0x52;
    if (!strcmp(n,"DOWN"))    return 0x51;
    if (!strcmp(n,"LEFT"))    return 0x50;
    if (!strcmp(n,"RIGHT"))   return 0x4F;
    if (!strcmp(n,"CAPSLOCK")) return 0x39;
    if (!strcmp(n,"PRINTSCREEN")||!strcmp(n,"PRTSC")||!strcmp(n,"PRTSCR")||!strcmp(n,"PRINT")) return 0x46;
    if (!strcmp(n,"SCROLLLOCK")||!strcmp(n,"SCRLOCK")) return 0x47;
    if (!strcmp(n,"PAUSE")||!strcmp(n,"BREAK"))  return 0x48;
    if (!strcmp(n,"NUMLOCK")||!strcmp(n,"NUMLCK")) return 0x53;
    if (!strcmp(n,"MENU")||!strcmp(n,"APPS"))    return 0x65;
    if (n[0]=='F' && isdigit((unsigned char)n[1])) {
        int num = atoi(n + 1);
        if (num >= 1 && num <= 12) return 0x3A + num - 1;
        if (num >= 13 && num <= 24) return 0x68 + num - 13;
    }
    if (strlen(n) == 1) {
        char c = (char)tolower((unsigned char)n[0]);
        if (c >= 'a' && c <= 'z') return 0x04 + (c - 'a');
        if (c >= '1' && c <= '9') return 0x1D + (c - '0');   // '1'->0x1E
        if (c == '0') return 0x27;
        switch (c) {
            case '-': return 0x2D; case '=': return 0x2E;
            case '[': return 0x2F; case ']': return 0x30;
            case '\\': return 0x31; case ';': return 0x33;
            case '\'': return 0x34; case '`': return 0x35;
            case ',': return 0x36; case '.': return 0x37; case '/': return 0x38;
        }
    }
    return -1;
}

// ASCII -> HID usage + shift (US layout). Для type text.
static int ascii_usage(char c, bool *shift)
{
    *shift = false;
    if (c >= 'a' && c <= 'z') return 0x04 + (c - 'a');
    if (c >= 'A' && c <= 'Z') { *shift = true; return 0x04 + (c - 'A'); }
    if (c >= '1' && c <= '9') {
        static const char shifted[] = ")!@#$%^&*("; (void)shifted;
        const char *p = strchr(")!@#$%^&*(", c);
        if (p) { *shift = true; return 0x1E + (p - ")!@#$%^&*("); }
        return 0x1D + (c - '0');
    }
    if (c == '0') { if (false) {} return 0x27; }
    switch (c) {
        case ' ': return 0x2C;
        case '\n': case '\r': return 0x28;
        case '\t': return 0x2B;
        case '-': return 0x2D; case '_': *shift=true; return 0x2D;
        case '=': return 0x2E; case '+': *shift=true; return 0x2E;
        case '[': return 0x2F; case '{': *shift=true; return 0x2F;
        case ']': return 0x30; case '}': *shift=true; return 0x30;
        case '\\': return 0x31; case '|': *shift=true; return 0x31;
        case ';': return 0x33; case ':': *shift=true; return 0x33;
        case '\'': return 0x34; case '"': *shift=true; return 0x34;
        case '`': return 0x35; case '~': *shift=true; return 0x35;
        case ',': return 0x36; case '<': *shift=true; return 0x36;
        case '.': return 0x37; case '>': *shift=true; return 0x37;
        case '/': return 0x38; case '?': *shift=true; return 0x38;
        case '!': *shift=true; return 0x1E;
        case '@': *shift=true; return 0x1F;
        case '#': *shift=true; return 0x20;
        case '$': *shift=true; return 0x21;
        case '%': *shift=true; return 0x22;
        case '^': *shift=true; return 0x23;
        case '&': *shift=true; return 0x24;
        case '*': *shift=true; return 0x25;
        case '(': *shift=true; return 0x26;
        case ')': *shift=true; return 0x27;
    }
    return -1;
}

/************* комбо клавиш *************/

static int parse_combo(char *combo, int *codes, int max)
{
    int n = 0;
    char *tok = strtok(combo, "+");
    while (tok && n < max) {
        while (*tok == ' ') tok++;
        int u = key_usage(tok);
        if (u < 0) { out("unknown key: "); outln(tok); return -1; }
        codes[n++] = u;
        tok = strtok(NULL, "+");
    }
    return n;
}

void press_combo(const char *combo)
{
    char tmp[96];
    strncpy(tmp, combo, sizeof(tmp) - 1);
    tmp[sizeof(tmp) - 1] = 0;
    int codes[10];
    int n = parse_combo(tmp, codes, 10);
    if (n <= 0) return;
    for (int i = 0; i < n - 1; i++) hid_down((uint8_t)codes[i], false);
    esp_rom_delay_us(10000);
    hid_down((uint8_t)codes[n - 1], false);
    esp_rom_delay_us(10000);
    hid_up((uint8_t)codes[n - 1], false);
    for (int i = n - 2; i >= 0; i--) hid_up((uint8_t)codes[i], false);
    outln("ok");
}

static void hold_combo(const char *combo, bool down)
{
    char tmp[96];
    strncpy(tmp, combo, sizeof(tmp) - 1);
    tmp[sizeof(tmp) - 1] = 0;
    int codes[10];
    int n = parse_combo(tmp, codes, 10);
    if (n <= 0) return;
    if (down) for (int i = 0; i < n; i++) hid_down((uint8_t)codes[i], false);
    else      for (int i = n - 1; i >= 0; i--) hid_up((uint8_t)codes[i], false);
    outln("ok");
}

/************* мышь *************/

static uint8_t mouse_button(const char *name)
{
    if (!name) return 1;
    char n[8] = {0};
    size_t i = 0;
    for (; name[i] && i < sizeof(n) - 1; i++) n[i] = (char)toupper((unsigned char)name[i]);
    if (!strcmp(n,"R")||!strcmp(n,"RIGHT")) return 2;
    if (!strcmp(n,"M")||!strcmp(n,"MIDDLE")) return 4;
    return 1;
}

static void move_mouse(int dx, int dy)
{
    hid_mouse_move((int16_t)dx, (int16_t)dy);
}

/************* consumer (медиа) *************/

#define C_VOL_INC   0x00E9
#define C_VOL_DEC   0x00EA
#define C_MUTE      0x00E2
#define C_PLAY_PAUSE 0x00CD
#define C_SCAN_NEXT 0x00B5
#define C_SCAN_PREV 0x00B6
#define C_STOP      0x00B7
#define C_BRIGHT_INC 0x006F
#define C_BRIGHT_DEC 0x0070

/************* кириллица (порт из Arduino-версии) *************/

static const uint16_t RU_LETTERS[32] = {
    0x0439,0x0446,0x0443,0x043A,0x0435,0x043D,0x0433,0x0448,0x0449,0x0437,0x0445,0x044A,
    0x0444,0x044B,0x0432,0x0430,0x043F,0x0440,0x043E,0x043B,0x0434,0x0436,0x044D,
    0x044F,0x0447,0x0441,0x043C,0x0438,0x0442,0x044C,0x0431,0x044E
};

typedef struct { char ch; uint8_t usage; bool shift; } RuPunct_t;
static const RuPunct_t RU_PUNCT[] = {
    {'.',0x38,false},{',',0x38,true},{'!',0x1E,true},{'?',0x24,true},
    {':',0x23,true},{';',0x21,true},{'(',0x26,true},{')',0x27,true},
    {'-',0x2D,false},{'=',0x2E,false},{'+',0x2E,true},{'_',0x2D,true},
    {'"',0x1F,true},{'%',0x22,true},{'&',0x24,true},{'*',0x25,true},{'#',0x20,true}
};

static int cyr_usage(uint16_t cp, bool *shift)
{
    *shift = false;
    uint16_t low = cp;
    if (low >= 0x0410 && low <= 0x042F) { low += 0x20; *shift = true; }
    if (low == 0x0401) { *shift = true; low = 0x0451; }
    if (low == 0x0451) return 0x35;
    if (low < 0x0430 || low > 0x044F) return -1;
    static const uint8_t KEYSEQ[33] = {
        'q','w','e','r','t','y','u','i','o','p',0x2F,0x30,
        'a','s','d','f','g','h','j','k','l',0x33,0x34,
        'z','x','c','v','b','n','m',0x36,0x37,0x38
    };
    for (int i = 0; i < 32; i++) {
        if (RU_LETTERS[i] == low) {
            uint8_t k = KEYSEQ[i];
            if (k >= 'a' && k <= 'z') return k - 'a' + 0x04;
            return k;
        }
    }
    return -1;
}

static const RuPunct_t *ru_punct_for(char c)
{
    for (size_t i = 0; i < sizeof(RU_PUNCT)/sizeof(RU_PUNCT[0]); i++)
        if (RU_PUNCT[i].ch == c) return &RU_PUNCT[i];
    return NULL;
}

// Умная печать UTF-8: кириллица -> ЙЦУКЕН, остальное -> EN
static void type_smart_text(const char *s, int delay_ms)
{
    const uint8_t *p = (const uint8_t *)s;
    while (*p) {
        uint32_t cp; int len = 1;
        if (*p < 0x80) { cp = *p; }
        else if ((*p & 0xE0) == 0xC0 && p[1]) { cp = ((p[0] & 0x1F) << 6) | (p[1] & 0x3F); len = 2; }
        else { p++; continue; }
        p += len;

        bool cyr = (cp >= 0x0400 && cp <= 0x04FF);
        if (cyr) {
            hid_set_layout(true);
            bool sh = false;
            int usage = cyr_usage((uint16_t)cp, &sh);
            if (usage >= 0) hid_tap((uint8_t)usage, sh);
        } else if (cp == ' ' || cp == '\n' || cp == '\t' || (cp >= '0' && cp <= '9')) {
            if (cp == '\n' || cp == '\r') hid_tap(0x28, false);
            else if (cp == '\t') hid_tap(0x2B, false);
            else if (cp == ' ') hid_tap(0x2C, false);
            else hid_tap((uint8_t)(cp == '0' ? 0x27 : 0x1D + (cp - '0')), false);
        } else if (cp < 128) {
            const RuPunct_t *rp = ru_punct_for((char)cp);
            if (hid_layout_ru() && rp) {
                hid_tap(rp->usage, rp->shift);
            } else {
                hid_set_layout(false);
                bool sh = false;
                int usage = ascii_usage((char)cp, &sh);
                if (usage >= 0) hid_tap((uint8_t)usage, sh);
            }
        }
        if (delay_ms > 0) vTaskDelay(pdMS_TO_TICKS(delay_ms));
    }
}

/************* AT-расписание (NVS "sched") *************/

void cmd_check_schedule(void)
{
    long t = now_sec();
    if (t < 1000000000) return;
    time_t tt = (time_t)t;
    struct tm *tmv = localtime(&tt);
    static int last_min = -1;
    int mm = tmv->tm_hour * 60 + tmv->tm_min;
    if (mm == last_min) return;
    last_min = mm;

    char hm[6];
    snprintf(hm, sizeof(hm), "%02d:%02d", tmv->tm_hour, tmv->tm_min);
    nvs_handle_t h = nvs_open_ro("sched");
    if (!h) return;
    for (int i = 0; i < 4; i++) {
        char key[4]; snprintf(key, sizeof(key), "s%d", i);
        char buf[160] = {0};
        size_t len = sizeof(buf);
        if (nvs_get_str(h, key, buf, &len) == ESP_OK && len >= 8 &&
            !strncmp(buf, hm, 5) && buf[5] == ' ') {
            ESP_LOGI(TAG, "[AT] %s -> %s", hm, buf + 6);
            cmd_handle(buf + 6);
        }
    }
    nvs_close(h);
}

/************* сетевые настройки (для SETNET) *************/

void net_apply_saved(void);   // в net.c: перечитать NVS и перезапустить AP
void net_get_ssid(char *out, size_t n);
void net_get_pass(char *out, size_t n);

/************* SD (заглушка до поставки модуля) *************/

/************* главная обработка команд *************/

void cmd_handle(char *line)
{
    while (*line == ' ' || *line == '\t') line++;
    size_t l = strlen(line);
    while (l > 0 && (line[l-1] == '\r' || line[l-1] == ' ' || line[l-1] == '\t')) line[--l] = 0;
    if (!l) return;
    char *arg = strchr(line, ' ');
    if (arg) { *arg++ = 0; while (*arg == ' ') arg++; }
    for (char *p = line; *p; p++) *p = (char)toupper((unsigned char)*p);

    if      (!strcmp(line,"PING")) outln("pong");
    else if (!strcmp(line,"ECHO")) {
        static bool serEcho = true;
        if (arg) { char a[8]={0}; sscanf(arg,"%7s",a); for(char*p=a;*p;p++)*p=(char)toupper((unsigned char)*p); serEcho = !strcmp(a,"ON")||!strcmp(a,"1"); }
        else serEcho = !serEcho;
        out("echo="); outln(serEcho ? "on" : "off");
    }
    else if (!strcmp(line,"HELP")) outln("ping|type|typed|press|keydown|keyup|release|move|move_smooth|click|dclick|down|up|scroll|drag|volup|voldown|mute|play|next|prev|lock|desktop|taskmgr|alt_tab|paste|open|panic|stats|layout|settime|at");
    else if (!strcmp(line,"TYPE")) { if (arg) { type_smart_text(arg, 2); outln("ok"); } else outln("usage: type <text>"); }
    else if (!strcmp(line,"TYPED")) {
        if (!arg) { outln("usage: typed <text> [delay]"); return; }
        char *sp = strchr(arg, ' ');
        int delay_ms = 12;
        if (sp) { *sp++ = 0; delay_ms = atoi(sp); if (delay_ms < 0) delay_ms = 0; if (delay_ms > 200) delay_ms = 200; }
        type_smart_text(arg, delay_ms);
        outln("ok");
    }
    else if (!strcmp(line,"LAYOUT")) {
        if (!arg) { out("layout="); outln(hid_layout_ru() ? "ru" : "en"); }
        else {
            char a[16] = {0}; sscanf(arg, "%15s", a);
            for (char *p = a; *p; p++) *p = (char)toupper((unsigned char)*p);
            if (!strcmp(a,"RU")) hid_set_layout(true);
            else if (!strcmp(a,"EN")) hid_set_layout(false);
            else if (!strcmp(a,"TOGGLE")) hid_set_layout(!hid_layout_ru());
            out("layout="); outln(hid_layout_ru() ? "ru" : "en");
        }
    }
    else if (!strcmp(line,"SETTIME")) {
        if (!arg) { outln("usage: settime <epoch> [tz]"); }
        else {
            long ep = atol(arg);
            char *sp = strchr(arg, ' ');
            int tz = sp ? atoi(sp + 1) : 3;
            cmd_set_time(ep, tz);
            out("time=");
            time_t t = (time_t)now_sec();
            struct tm *tmv = localtime(&t);
            char tb[24]; strftime(tb, sizeof(tb), "%H:%M:%S", tmv);
            outln(tb);
        }
    }
    else if (!strcmp(line,"TIME")) {
        time_t t = (time_t)now_sec();
        struct tm *tmv = localtime(&t);
        char tb[24]; strftime(tb, sizeof(tb), "%Y-%m-%d %H:%M:%S", tmv);
        outln(tb);
    }
    else if (!strcmp(line,"AT")) {
        if (!arg) {
            nvs_handle_t h = nvs_open_ro("sched");
            if (h) {
                for (int i = 0; i < 4; i++) {
                    char key[4]; snprintf(key, sizeof(key), "s%d", i);
                    char buf[160] = {0}; size_t len = sizeof(buf);
                    if (nvs_get_str(h, key, buf, &len) == ESP_OK && len > 2) {
                        out("at"); outi(i); out(": "); outln(buf);
                    }
                }
                nvs_close(h);
            }
        } else {
            char a[16] = {0}; sscanf(arg, "%15s", a);
            for (char *p = a; *p; p++) *p = (char)toupper((unsigned char)*p);
            if (!strcmp(a,"CLR")) {
                nvs_handle_t h = nvs_open_rw("sched");
                if (h) {
                    for (int i = 0; i < 4; i++) { char key[4]; snprintf(key,sizeof(key),"s%d",i); nvs_set_str(h,key,""); }
                    nvs_commit(h); nvs_close(h);
                }
                outln("cleared");
            } else {
                int colon = (arg[1] == ':') ? 1 : (arg[2] == ':') ? 2 : -1;
                if (colon < 0 || arg[colon+1] != ' ') outln("usage: at HH:MM <cmd>");
                else {
                    nvs_handle_t h = nvs_open_rw("sched");
                    int slot = -1;
                    if (h) {
                        for (int i = 0; i < 4; i++) {
                            char key[4]; snprintf(key,sizeof(key),"s%d",i);
                            size_t len = 0;
                            if (nvs_get_str(h, key, NULL, &len) != ESP_OK || len <= 1) { slot = i; break; }
                        }
                        if (slot < 0) slot = 0;
                        char key[4]; snprintf(key,sizeof(key),"s%d",slot);
                        nvs_set_str(h, key, arg);
                        nvs_commit(h); nvs_close(h);
                    }
                    out("at saved slot "); outi(slot); outln("");
                }
            }
        }
    }
    else if (!strcmp(line,"PRESS")||!strcmp(line,"KEY")) { if (arg) press_combo(arg); else outln("usage: press CTRL+C"); }
    else if (!strcmp(line,"KEYDOWN")||!strcmp(line,"HOLD")) { if (arg) hold_combo(arg,true); else outln("usage: keydown CTRL"); }
    else if (!strcmp(line,"KEYUP")) { if (arg) hold_combo(arg,false); else outln("usage: keyup CTRL"); }
    else if (!strcmp(line,"RELEASE")) { hid_release_all(); outln("ok"); }
    else if (!strcmp(line,"MOVE")) {
        int dx=0,dy=0;
        if (arg && sscanf(arg,"%d %d",&dx,&dy)==2) { move_mouse(dx,dy); outln("ok"); }
        else outln("usage: move <dx> <dy>");
    }
    else if (!strcmp(line,"MOVE_SMOOTH")) {
        int dx=0,dy=0,steps=0;
        if (arg && sscanf(arg,"%d %d %d",&dx,&dy,&steps)>=2) {
            if (steps <= 0) steps = 8;
            if (steps > 40) steps = 40;
            for (int i = 0; i < steps; i++) { move_mouse(dx/steps, dy/steps); vTaskDelay(pdMS_TO_TICKS(8)); }
            move_mouse(dx%steps, dy%steps);
            outln("ok");
        } else outln("usage: move_smooth <dx> <dy> [steps]");
    }
    else if (!strcmp(line,"CLICK")) { hid_mouse_click(mouse_button(arg)); outln("ok"); }
    else if (!strcmp(line,"DCLICK")) { hid_mouse_click(mouse_button(arg)); esp_rom_delay_us(40000); hid_mouse_click(mouse_button(arg)); outln("ok"); }
    else if (!strcmp(line,"DOWN")) { hid_mouse_down(mouse_button(arg)); outln("ok"); }
    else if (!strcmp(line,"UP")) { hid_mouse_up(mouse_button(arg)); outln("ok"); }
    else if (!strcmp(line,"SCROLL")) {
        int w = arg ? atoi(arg) : 0;
        if (w > 127) w = 127;
        if (w < -127) w = -127;
        hid_mouse_wheel((int8_t)w); outln("ok");
    }
    else if (!strcmp(line,"DRAG")) {
        int dx=0,dy=0; char btn[8]={0};
        if (arg && sscanf(arg,"%d %d %7s",&dx,&dy,btn)==3) {
            uint8_t b = mouse_button(btn);
            hid_mouse_down(b);
            for (int i = 0; i < 12; i++) { move_mouse(dx/12, dy/12); vTaskDelay(pdMS_TO_TICKS(12)); }
            hid_mouse_up(b);
            outln("ok");
        } else outln("usage: drag <dx> <dy> [l|r|m]");
    }
    else if (!strcmp(line,"PANIC")) {
        hid_release_all();
        hid_mouse_down(0);
        outln("ok");
    }
    else if (!strcmp(line,"STATUS")) {
        char ssid[33]={0}, pass[65]={0};
        net_get_ssid(ssid, sizeof(ssid)); net_get_pass(pass, sizeof(pass));
        out("ssid="); out(ssid); out(" ip=");
        esp_netif_t *ap = esp_netif_get_handle_from_ifkey("WIFI_AP_DEF");
        esp_netif_ip_info_t ipi;
        if (ap && esp_netif_get_ip_info(ap, &ipi) == ESP_OK) {
            char ip[16]; snprintf(ip,sizeof(ip),IPSTR,IP2STR(&ipi.ip)); out(ip);
        }
        out("\nstations=");
        {
            wifi_sta_list_t sl;
            esp_wifi_ap_get_sta_list(&sl);
            outi(sl.num);
        }
    }
    else if (!strcmp(line,"VOLUP")) { hid_consumer(C_VOL_INC); outln("ok"); }
    else if (!strcmp(line,"VOLDOWN")) { hid_consumer(C_VOL_DEC); outln("ok"); }
    else if (!strcmp(line,"MUTE")) { hid_consumer(C_MUTE); outln("ok"); }
    else if (!strcmp(line,"PLAY")||!strcmp(line,"PLAYPAUSE")||!strcmp(line,"PAUSE")) { hid_consumer(C_PLAY_PAUSE); outln("ok"); }
    else if (!strcmp(line,"NEXT")) { hid_consumer(C_SCAN_NEXT); outln("ok"); }
    else if (!strcmp(line,"PREV")) { hid_consumer(C_SCAN_PREV); outln("ok"); }
    else if (!strcmp(line,"STOPMEDIA")) { hid_consumer(C_STOP); outln("ok"); }
    else if (!strcmp(line,"BRIGHTNESS_UP")) { hid_consumer(C_BRIGHT_INC); outln("ok"); }
    else if (!strcmp(line,"BRIGHTNESS_DOWN")) { hid_consumer(C_BRIGHT_DEC); outln("ok"); }
    else if (!strcmp(line,"STATS")) {
        float temp = 0;
        static temperature_sensor_handle_t tsens = NULL;
        if (!tsens) {
            temperature_sensor_config_t cfg = TEMPERATURE_SENSOR_CONFIG_DEFAULT(10, 50);
            if (temperature_sensor_install(&cfg, &tsens) == ESP_OK) temperature_sensor_enable(tsens);
        }
        if (tsens && temperature_sensor_get_celsius(tsens, &temp) != ESP_OK) temp = 0;
        wifi_sta_list_t sl;
        esp_wifi_ap_get_sta_list(&sl);
        int rssi = (sl.num > 0) ? sl.sta[0].rssi : 0;
        uint8_t chan = 0;
        wifi_config_t wc;
        if (esp_wifi_get_config(WIFI_IF_AP, &wc) == ESP_OK) chan = wc.ap.channel;
        char j[512];
        snprintf(j, sizeof(j),
            "{\"uptime_ms\":%lld,\"free_heap\":%u,\"min_heap\":%u,"
            "\"temp_c\":%.1f,\"channel\":%d,\"rssi\":%d,\"stations\":%d}",
            (long long)(esp_timer_get_time()/1000),
            (unsigned)esp_get_free_heap_size(), (unsigned)esp_get_minimum_free_heap_size(),
            temp, (int)chan, rssi, (int)sl.num);
        outln(j);
    }
    else if (!strcmp(line,"LOCK")) press_combo("WIN+L");
    else if (!strcmp(line,"DESKTOP")) press_combo("WIN+D");
    else if (!strcmp(line,"TASKMGR")) press_combo("CTRL+SHIFT+ESC");
    else if (!strcmp(line,"ALT_TAB")) press_combo("ALT+TAB");
    else if (!strcmp(line,"PASTE")) { press_combo("CTRL+V"); outln("ok"); }
    else if (!strcmp(line,"OPEN")) {
        if (arg) {
            press_combo("WIN+R"); vTaskDelay(pdMS_TO_TICKS(350));
            type_smart_text(arg, 2); vTaskDelay(pdMS_TO_TICKS(250));
            press_combo("ENTER");
        } else outln("usage: open <url|program>");
    }
    else if (!strcmp(line,"SETNET")) {
        // setnet <ssid> <pass> <chan>
        if (!arg) outln("usage: setnet <ssid> <pass> <chan>");
        else {
            char ssid[33]={0}, pass[65]={0}; int chan=6;
            char *sp1 = strchr(arg,' ');
            if (sp1) {
                *sp1++=0;
                char *sp2 = strchr(sp1,' ');
                if (sp2) {
                    *sp2++=0;
                    strncpy(ssid,arg,sizeof(ssid)-1);
                    strncpy(pass,sp1,sizeof(pass)-1);
                    chan = atoi(sp2);
                    if (chan < 1 || chan > 13) chan = 6;
                    nvs_handle_t h = nvs_open_rw("net");
                    if (h) {
                        nvs_set_str(h,"ssid",ssid); nvs_set_str(h,"pass",pass); nvs_set_i32(h,"chan",chan);
                        nvs_commit(h); nvs_close(h);
                    }
                    outln("saved, restarting AP");
                    vTaskDelay(pdMS_TO_TICKS(200));
                    net_apply_saved();
                } else outln("usage: setnet <ssid> <pass> <chan>");
            } else outln("usage: setnet <ssid> <pass> <chan>");
        }
    }
    else if (!strcmp(line,"SDINFO")||!strcmp(line,"SDLS")||!strcmp(line,"SDCAT")||!strcmp(line,"SDWRITE")) {
        outln("sd not available");   // модуль ещё не подключён
    }
    else if (!strcmp(line,"RESTART")) { outln("restarting"); vTaskDelay(pdMS_TO_TICKS(100)); esp_restart(); }
    else if (!strcmp(line,"REBOOT"))  { outln("rebooting");  vTaskDelay(pdMS_TO_TICKS(100)); esp_restart(); }
    else if (!strncmp(line,"SD",2)==0) { outln("sd not available"); }
    else { out("?"); outln(line); }
}
