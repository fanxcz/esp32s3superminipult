/*
 * ws.c — минимальный WebSocket-сервер (RFC 6455) на lwIP socket.
 * Порт 8765. Текстовые кадры -> JSON {"cmd":..,"args":[..]} -> cmd_handle.
 */
#include <string.h>
#include <stdlib.h>
#include <errno.h>
#include <unistd.h>
#include <sys/socket.h>
#include <netinet/in.h>
#include <arpa/inet.h>

#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "esp_log.h"
#include "esp_mac.h"
#include "mbedtls/sha1.h"
#include "mbedtls/base64.h"

#include "cmd.h"

static const char *TAG = "ws";
#define WS_PORT 8765
#define WS_GUID "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

static int listen_fd = -1;
static volatile int client_fd = -1;

// ---------------------------------------------------------------- JSON (char*)

static const char *jkey(const char *s, const char *key)
{
    char pat[32];
    snprintf(pat, sizeof(pat), "\"%s\"", key);
    const char *p = strstr(s, pat);
    if (!p) return NULL;
    p += strlen(pat);
    while (*p == ' ' || *p == '\t') p++;
    if (*p != ':') return NULL;
    p++;
    while (*p == ' ' || *p == '\t') p++;
    return p;
}

static const char *jstr(const char *p, char *dst, size_t cap)
{
    if (!p || *p != '"') return NULL;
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

static void jnum(const char *p, char *dst, size_t cap)
{
    size_t n = 0;
    if (p && *p == '-') { if (n + 1 < cap) dst[n++] = '-'; p++; }
    while (p && *p >= '0' && *p <= '9') { if (n + 1 < cap) dst[n++] = *p; p++; }
    if (!n) { dst[0] = '0'; n = 1; }
    dst[n] = 0;
}

// ---------------------------------------------------------------- send

static int ws_send_frame(int fd, uint8_t opcode, const void *payload, size_t len)
{
    uint8_t hdr[10];
    size_t hl = 0;
    hdr[hl++] = 0x80 | opcode;
    if (len < 126) hdr[hl++] = (uint8_t)len;
    else if (len <= 0xFFFF) {
        hdr[hl++] = 126;
        hdr[hl++] = (uint8_t)(len >> 8);
        hdr[hl++] = (uint8_t)len;
    } else {
        hdr[hl++] = 127;
        for (int i = 7; i >= 0; i--) hdr[hl++] = (uint8_t)((uint64_t)len >> (i * 8));
    }
    if (send(fd, hdr, hl, 0) < 0) return -1;
    if (len && send(fd, payload, len, 0) < 0) return -1;
    return 0;
}

static int ws_send_text(int fd, const char *s)
{
    return ws_send_frame(fd, 0x1, s, strlen(s));
}

// JSON-экранирование reply -> out
static size_t jesc_into(const char *in, char *out, size_t cap)
{
    size_t o = 0;
    for (size_t i = 0; in[i] && o + 8 < cap; i++) {
        char c = in[i];
        const char *e = NULL;
        char tmp[8];
        if (c == '"') e = "\\\"";
        else if (c == '\\') e = "\\\\";
        else if (c == '\n') e = "\\n";
        else if (c == '\r') e = "\\r";
        else if (c == '\t') e = "\\t";
        else if ((unsigned char)c < 0x20) { snprintf(tmp, sizeof(tmp), "\\u%04x", (unsigned char)c); e = tmp; }
        if (e) { size_t l = strlen(e); memcpy(out + o, e, l); o += l; }
        else out[o++] = c;
    }
    out[o] = 0;
    return o;
}

// ---------------------------------------------------------------- handshake

static int ws_handshake(int fd)
{
    char buf[2048];
    size_t len = 0;
    // читаем заголовок
    while (len < sizeof(buf) - 1) {
        int r = recv(fd, buf + len, 1, 0);
        if (r <= 0) return -1;
        len++;
        if (len >= 4 && !memcmp(buf + len - 4, "\r\n\r\n", 4)) break;
    }
    buf[len] = 0;
    const char *key = NULL;
    const char *p = strstr(buf, "Sec-WebSocket-Key:");
    if (!p) p = strstr(buf, "sec-websocket-key:");
    if (p) {
        p += 18;
        while (*p == ' ') p++;
        key = p;
    }
    if (!key) { ESP_LOGW(TAG, "no ws key"); return -1; }
    char keybuf[64];
    size_t kl = 0;
    while (key[kl] && key[kl] != '\r' && key[kl] != '\n' && kl < sizeof(keybuf) - 1) { keybuf[kl] = key[kl]; kl++; }
    keybuf[kl] = 0;

    // accept = base64(sha1(key + GUID))
    char sha_in[128];
    snprintf(sha_in, sizeof(sha_in), "%s%s", keybuf, WS_GUID);
    uint8_t sha[20];
    mbedtls_sha1((const uint8_t *)sha_in, strlen(sha_in), sha);
    char accept_b64[32];
    size_t alen = 0;
    mbedtls_base64_encode((uint8_t *)accept_b64, sizeof(accept_b64), &alen, sha, 20);
    accept_b64[alen] = 0;

    char resp[256];
    int rl = snprintf(resp, sizeof(resp),
        "HTTP/1.1 101 Switching Protocols\r\n"
        "Upgrade: websocket\r\nConnection: Upgrade\r\n"
        "Sec-WebSocket-Accept: %s\r\n\r\n", accept_b64);
    return send(fd, resp, rl, 0);
}

// ---------------------------------------------------------------- frames

static int read_full(int fd, void *buf, size_t n)
{
    size_t off = 0;
    while (off < n) {
        int r = recv(fd, (char *)buf + off, n - off, 0);
        if (r <= 0) return -1;
        off += (size_t)r;
    }
    return 0;
}

// вернуть длину payload или -1; payload уже в buf
static long ws_read_frame(int fd, uint8_t *opcode, uint8_t *buf, size_t cap)
{
    uint8_t h[2];
    if (read_full(fd, h, 2) < 0) return -1;
    bool masked = (h[1] & 0x80) != 0;
    uint64_t len = h[1] & 0x7F;
    if (len == 126) {
        uint8_t b[2]; if (read_full(fd, b, 2) < 0) return -1;
        len = ((uint64_t)b[0] << 8) | b[1];
    } else if (len == 127) {
        uint8_t b[8]; if (read_full(fd, b, 8) < 0) return -1;
        len = 0; for (int i = 0; i < 8; i++) len = (len << 8) | b[i];
    }
    if (len > 65536) return -2;
    uint8_t mask[4] = {0};
    if (masked && read_full(fd, mask, 4) < 0) return -1;
    if (len > cap) {
        // пропускаем payload
        uint8_t tmp[512];
        uint64_t left = len;
        while (left) {
            size_t chunk = left > sizeof(tmp) ? sizeof(tmp) : (size_t)left;
            if (read_full(fd, tmp, chunk) < 0) return -1;
            if (masked) for (size_t i = 0; i < chunk; i++) tmp[i] ^= mask[i & 3];
            left -= chunk;
        }
        return 0;   // пропущено
    }
    if (len && read_full(fd, buf, (size_t)len) < 0) return -1;
    if (masked) for (size_t i = 0; i < len; i++) buf[i] ^= mask[i & 3];
    *opcode = h[0] & 0x0F;
    return (long)len;
}

// ---------------------------------------------------------------- команда -> line

// {"id":N,"cmd":"move","args":["10","5"],"token":"..."} -> "move 10 5"
static void json_to_cmd(const char *msg, char *line, size_t cap)
{
    const char *p;
    line[0] = 0;
    if ((p = jkey(msg, "event")) && *p == '"') {
        char ev[32];
        jstr(p, ev, sizeof(ev));
        if (!strcmp(ev, "ping")) {
            const char *tp = jkey(msg, "ts");
            char tb[24]; jnum(tp, tb, sizeof(tb));
            snprintf(line, cap, "{\"event\":\"pong\",\"ts\":%s}", tb);
            return;   // caller отправит как есть (не команду)
        }
        if (!strcmp(ev, "pong")) { line[0] = 1; return; }  // маркер "пропустить"
    }
    char cmd[64];
    if (!(p = jkey(msg, "cmd")) || !jstr(p, cmd, sizeof(cmd))) { line[0] = 0; return; }
    size_t o = snprintf(line, cap, "%s", cmd);
    if ((p = jkey(msg, "args")) && *p == '[') {
        p++;
        for (int i = 0; i < 8 && *p && o < cap - 2; i++) {
            while (*p == ' ' || *p == ',' || *p == '\t') p++;
            if (*p == ']' || !*p) break;
            if (*p == '"') {
                char ab[256];
                jstr(p, ab, sizeof(ab));
                o += snprintf(line + o, cap - o, " %s", ab);
            } else p++;
        }
    }
}

// ---------------------------------------------------------------- сервер

static void ws_client_task(void *arg)
{
    int fd = (int)(intptr_t)arg;
    static uint8_t buf[2048];
    client_fd = fd;
    if (ws_handshake(fd) < 0) { close(fd); client_fd = -1; vTaskDelete(NULL); }
    ESP_LOGI(TAG, "client connected");

    while (client_fd == fd) {
        uint8_t opcode;
        long n = ws_read_frame(fd, &opcode, buf, sizeof(buf));
        if (n < 0) break;
        if (n == 0) continue;
        buf[n] = 0;

        if (opcode == 0x8) break;                    // close
        if (opcode == 0x9) {                          // ping -> pong
            ws_send_frame(fd, 0xA, buf, (size_t)n);
            continue;
        }
        if (opcode == 0xA) continue;                  // pong
        if (opcode != 0x1 && opcode != 0x0) continue; // только текст
        if (opcode == 0x0) continue;                  // фрагментация не нужна

        char cmdline[600];
        json_to_cmd((char *)buf, cmdline, sizeof(cmdline));
        if (!cmdline[0]) continue;
        if (cmdline[0] == 1) continue;                // pong marker
        if (cmdline[0] == '{') {                       // event pong reply
            ws_send_text(fd, cmdline);
            continue;
        }

        cmd_reply_clear();
        cmd_handle(cmdline);

        // ответ {"id":..,"ok":true,"reply":".."}
        char outbuf[2600];
        const char *idp = jkey((char *)buf, "id");
        char idb[20] = "0";
        jnum(idp, idb, sizeof(idb));
        int o = snprintf(outbuf, sizeof(outbuf), "{\"id\":%s,\"ok\":true,\"reply\":\"", idb);
        o += (int)jesc_into(cmd_reply(), outbuf + o, sizeof(outbuf) - o - 4);
        o += snprintf(outbuf + o, sizeof(outbuf) - o, "\"}");
        if (ws_send_text(fd, outbuf) < 0) break;
    }
    close(fd);
    if (client_fd == fd) client_fd = -1;
    ESP_LOGI(TAG, "client disconnected");
    vTaskDelete(NULL);
}

static void ws_accept_task(void *arg)
{
    for (;;) {
        struct sockaddr_in cli;
        socklen_t clen = sizeof(cli);
        int fd = accept(listen_fd, (struct sockaddr *)&cli, &clen);
        if (fd < 0) { vTaskDelay(pdMS_TO_TICKS(500)); continue; }
        if (client_fd >= 0) { close(fd); continue; }   // один клиент
        xTaskCreate(ws_client_task, "ws_client", 6144, (void *)(intptr_t)fd, 5, NULL);
    }
}

void ws_server_start(void)
{
    listen_fd = socket(AF_INET, SOCK_STREAM, 0);
    int one = 1;
    setsockopt(listen_fd, SOL_SOCKET, SO_REUSEADDR, &one, sizeof(one));
    struct sockaddr_in a = {0};
    a.sin_family = AF_INET;
    a.sin_addr.s_addr = htonl(INADDR_ANY);
    a.sin_port = htons(WS_PORT);
    if (bind(listen_fd, (struct sockaddr *)&a, sizeof(a)) < 0 || listen(listen_fd, 2) < 0) {
        ESP_LOGE(TAG, "ws listen failed");
        return;
    }
    xTaskCreate(ws_accept_task, "ws_accept", 4096, NULL, 4, NULL);
    ESP_LOGI(TAG, "ws on :%d", WS_PORT);
}
