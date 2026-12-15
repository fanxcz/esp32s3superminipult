#include <assert.h>
#include <stdbool.h>
#include <stdint.h>
#include <string.h>
uint64_t npp_fw_handle_request(bool, bool, bool, uint64_t);
uint64_t npp_fw_serial_feed(uint64_t, uint64_t);
uint64_t npp_fw_serial_action(uint64_t);
uint64_t npp_fw_request_admission(bool, bool, uint64_t);
static bool send_ok = true;
static const char *input;
static uint64_t kind, last_x, last_y, emitted;
bool npp_hal_start(void) { return false; }
void npp_hal_serial_poll(void) {}
void npp_hal_idle(void) {}
uint64_t npp_hal_request_length(void) { return strlen(input); }
uint64_t npp_hal_request_byte(uint64_t i) { return i < strlen(input) ? (unsigned char)input[i] : 256; }
bool npp_hal_emit_action(uint64_t k, uint64_t x, uint64_t y) {
    assert(k == kind);
    last_x = x;
    last_y = y;
    ++emitted;
    return send_ok;
}
static uint64_t serial_line(const char *text) {
    uint64_t state = 0;
    while (*text) state = npp_fw_serial_feed(state, (unsigned char)*text++);
    return npp_fw_serial_action(state);
}
int main(void) {
    assert(serial_line("HELLO") == 1);
    assert(serial_line("PING\\r") == 2);
    assert(serial_line("PING") == 2);
    assert(serial_line("PINGX") == 0);
    assert(serial_line("HELLOX") == 0);
    assert(serial_line("hello") == 0);
    assert(serial_line("") == 0);
    assert(npp_fw_serial_action(npp_fw_serial_feed(0, 0)) == 0);
    assert(npp_fw_serial_action(npp_fw_serial_feed(0, 255)) == 0);
    assert(npp_fw_request_admission(false, true, 4) == 403);
    assert(npp_fw_request_admission(true, false, 4) == 403);
    assert(npp_fw_request_admission(true, true, 0) == 400);
    assert(npp_fw_request_admission(true, true, 19) == 400);
    assert(npp_fw_request_admission(true, true, 18) == 200);
    input = "move -127 127"; kind = 1;
    assert(npp_fw_handle_request(true, true, true, 2999) == 200);
    assert(last_x == 0 && last_y == 254 && emitted == 1);
    assert(npp_fw_handle_request(false, true, true, 0) == 403);
    assert(npp_fw_handle_request(true, false, true, 0) == 403);
    assert(npp_fw_handle_request(true, true, false, 0) == 409);
    assert(npp_fw_handle_request(true, true, true, 3000) == 409);
    const char *bad[] = {"move 128 0", "move 0 -128", "move - 0", "move 0", "move  1", "move 1 1 1", "move +1 0", "MOVE 0 0", "left ", "rightx", "scroll ", "scroll 128", "previousx", "left\t"};
    for (unsigned i = 0; i < sizeof(bad)/sizeof(*bad); ++i) {
        input = bad[i];
        assert(npp_fw_handle_request(true, true, true, 0) == 400);
    }
    assert(emitted == 1);
    input = "scroll -3"; kind = 2;
    assert(npp_fw_handle_request(true, true, true, 0) == 200);
    assert(last_x == 124 && last_y == 127);
    input = "left"; kind = 3;
    assert(npp_fw_handle_request(true, true, true, 0) == 200);
    assert(last_x == 127 && last_y == 127);
    const char *actions[] = {"left", "right", "next", "previous", "escape"};
    for (unsigned i = 0; i < 5; ++i) {
        input = actions[i]; kind = i + 3;
        assert(npp_fw_handle_request(true, true, true, 0) == 200);
        assert(last_x == 127 && last_y == 127);
    }
    input = "left"; kind = 3; send_ok = false;
    assert(npp_fw_handle_request(true, true, true, 0) == 503);
    input = "unknown"; kind = 0;
    assert(npp_fw_handle_request(true, true, true, 0) == 400);
}
