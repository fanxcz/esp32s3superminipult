#include <assert.h>
#include <stdbool.h>
#include <stdint.h>

bool npp_fw_motion_allowed(uint64_t magnitude);
bool npp_fw_companion_ready(uint64_t elapsed_ms);
bool npp_fw_action_allowed(bool authenticated, bool same_origin, bool connected, uint64_t elapsed_ms);
void npp_fw_step(void);

static unsigned phase;

void npp_hal_serial_poll(void) { assert(phase++ == 0); }
void npp_hal_http_poll(void) { assert(phase++ == 1); }
void npp_hal_idle(void) { assert(phase++ == 2); }

int main(void) {
    assert(npp_fw_motion_allowed(127));
    assert(!npp_fw_motion_allowed(128));
    assert(!npp_fw_motion_allowed(UINT64_MAX));
    assert(npp_fw_companion_ready(2999));
    assert(!npp_fw_companion_ready(3000));
    for (unsigned flags = 0; flags < 8; ++flags) {
        assert(npp_fw_action_allowed(flags & 1, flags & 2, flags & 4, 2999) == (flags == 7));
        assert(!npp_fw_action_allowed(flags & 1, flags & 2, flags & 4, 3000));
    }
    npp_fw_step();
    assert(phase == 3);
    return 0;
}
