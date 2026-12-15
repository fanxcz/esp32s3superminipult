#include <assert.h>
#include <stdbool.h>
#include <stdint.h>
#include <string.h>
uint64_t npp_fw_handle_request(bool, bool, bool, uint64_t);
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
    return true;
}
int main(void) {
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
    input = "unknown"; kind = 0;
    assert(npp_fw_handle_request(true, true, true, 0) == 400);
}
