#pragma once
#include <stdint.h>
#include "FirmwareMode.h"

#if PULT_NPP_FIRMWARE
extern "C" bool npp_fw_game_axis_allowed(uint64_t magnitude);
extern "C" bool npp_fw_game_buttons_allowed(uint64_t buttons);
extern "C" bool npp_fw_game_expired(uint64_t elapsed_ms);
extern "C" bool npp_fw_pointer_expired(uint64_t elapsed_ms);
extern "C" uint64_t npp_fw_motion_limit(void);
#endif

namespace PultPolicy {

inline bool gameAxisAllowed(int value) {
    const uint64_t magnitude = value < 0 ? uint64_t(-int64_t(value)) : uint64_t(value);
#if PULT_NPP_FIRMWARE
    return npp_fw_game_axis_allowed(magnitude);
#else
    return magnitude <= 127;
#endif
}

inline bool gameButtonsAllowed(int value) {
    if (value < 0) return false;
#if PULT_NPP_FIRMWARE
    return npp_fw_game_buttons_allowed(uint64_t(value));
#else
    return value <= 65535;
#endif
}

inline bool gameExpired(uint32_t elapsedMs) {
#if PULT_NPP_FIRMWARE
    return npp_fw_game_expired(elapsedMs);
#else
    return elapsedMs > 700;
#endif
}

inline bool pointerExpired(uint32_t elapsedMs) {
#if PULT_NPP_FIRMWARE
    return npp_fw_pointer_expired(elapsedMs);
#else
    return elapsedMs > 12000;
#endif
}

inline int motionLimit() {
#if PULT_NPP_FIRMWARE
    return static_cast<int>(npp_fw_motion_limit());
#else
    return 4096;
#endif
}

}
