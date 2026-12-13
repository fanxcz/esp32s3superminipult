#include <stdint.h>
#include <stdbool.h>

bool npp_fw_motion_allowed(uint64_t v_magnitude);
bool npp_fw_companion_ready(uint64_t v_elapsed_ms);

bool npp_fw_motion_allowed(uint64_t v_magnitude) {
    return (v_magnitude <= UINT64_C(127));
}

bool npp_fw_companion_ready(uint64_t v_elapsed_ms) {
    return (v_elapsed_ms < UINT64_C(3000));
}
