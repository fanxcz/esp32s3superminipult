#pragma once
#include <stdint.h>
#include <stddef.h>
#include "FirmwareMode.h"

#if PULT_NPP_FIRMWARE
extern "C" uint64_t npp_fw_mouse_command(uint64_t, uint64_t, uint64_t);
extern "C" uint64_t npp_fw_mouse_button(uint64_t);
extern "C" bool npp_fw_motion_frame_valid(uint64_t, uint64_t, bool);
extern "C" uint64_t npp_fw_motion_frame_field(uint64_t, uint64_t);
extern "C" uint64_t npp_fw_motion_axis_biased(uint64_t);
extern "C" uint64_t npp_fw_motion_sequence_gap(uint64_t, uint64_t);
extern "C" uint64_t npp_fw_decimal_digit(uint64_t, uint64_t, bool);
extern "C" uint64_t npp_fw_mouse_button(uint64_t);
extern "C" bool npp_fw_keyboard_chord_allowed(uint64_t);
extern "C" bool npp_fw_game_report_allowed(uint64_t, uint64_t, uint64_t, uint64_t, uint64_t);
extern "C" bool npp_fw_game_axis_allowed(uint64_t magnitude);
extern "C" bool npp_fw_game_buttons_allowed(uint64_t buttons);
extern "C" bool npp_fw_release_due(uint64_t, bool);
extern "C" bool npp_fw_game_expired(uint64_t elapsed_ms);
extern "C" bool npp_fw_pointer_expired(uint64_t elapsed_ms);
extern "C" uint64_t npp_fw_pointer_distance(uint64_t);
extern "C" uint64_t npp_fw_pointer_steps(uint64_t, bool);
extern "C" uint64_t npp_fw_wheel_distance(uint64_t);
extern "C" uint64_t npp_fw_motion_limit(void);
extern "C" uint64_t npp_fw_pointer_report_count(uint64_t);
extern "C" uint64_t npp_fw_pointer_position(uint64_t, uint64_t, uint64_t);
#endif

namespace PultPolicy {

struct MotionFrame { uint16_t id; int x; int y; };

inline bool decodeMotionFrame(const uint8_t *data, size_t length, bool authenticated, MotionFrame &frame) {
    if (!data || !length) return false;
#if PULT_NPP_FIRMWARE
    if (!npp_fw_motion_frame_valid(length, data[0], authenticated)) return false;
    uint64_t word = 0;
    for (unsigned i = 0; i < 7; ++i) word |= uint64_t(data[i]) << (8 * i);
    frame.id = uint16_t(npp_fw_motion_frame_field(word, 0));
    frame.x = int(npp_fw_motion_axis_biased(npp_fw_motion_frame_field(word, 1))) - 32768;
    frame.y = int(npp_fw_motion_axis_biased(npp_fw_motion_frame_field(word, 2))) - 32768;
#else
    if (!authenticated || length != 7 || data[0] != 3) return false;
    frame.id = uint16_t(data[1] | (data[2] << 8));
    frame.x = int((data[3] | (data[4] << 8)) ^ 32768) - 32768;
    frame.y = int((data[5] | (data[6] << 8)) ^ 32768) - 32768;
#endif
    return true;
}

inline uint16_t motionSequenceGap(uint16_t previous, uint16_t current) {
#if PULT_NPP_FIRMWARE
    return uint16_t(npp_fw_motion_sequence_gap(previous, current));
#else
    return uint16_t(current - previous - 1);
#endif
}

inline bool keyboardChordAllowed(int count) {
    if (count < 0) return false;
#if PULT_NPP_FIRMWARE
    return npp_fw_keyboard_chord_allowed(uint64_t(count));
#else
    return count >= 1 && count <= 10;
#endif
}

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

inline bool gameReportAllowed(int x, int y, int rx, int ry, int buttons) {
    if (buttons < 0) return false;
#if PULT_NPP_FIRMWARE
    auto magnitude = [](int v) -> uint64_t { return v < 0 ? uint64_t(-int64_t(v)) : uint64_t(v); };
    return npp_fw_game_report_allowed(magnitude(x), magnitude(y), magnitude(rx), magnitude(ry), uint64_t(buttons));
#else
    return gameAxisAllowed(x) && gameAxisAllowed(y) && gameAxisAllowed(rx) && gameAxisAllowed(ry) && gameButtonsAllowed(buttons);
#endif
}

inline bool gameExpired(uint32_t elapsedMs) {
#if PULT_NPP_FIRMWARE
    return npp_fw_game_expired(elapsedMs);
#else
    return elapsedMs > 700;
#endif
}

inline bool releaseDue(uint32_t elapsedMs, bool pending) {
#if PULT_NPP_FIRMWARE
    return npp_fw_release_due(elapsedMs, pending);
#else
    return pending ? elapsedMs >= 50 : gameExpired(elapsedMs);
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


inline int pointerDelta(int value, bool wheel = false) {
    const uint64_t distance = value < 0 ? uint64_t(-int64_t(value)) : uint64_t(value);
#if PULT_NPP_FIRMWARE
    const int result = int(wheel ? npp_fw_wheel_distance(distance) : npp_fw_pointer_distance(distance));
#else
    const uint64_t limit = wheel ? 127 : motionLimit();
    const int result = int(distance > limit ? limit : distance);
#endif
    return value < 0 ? -result : result;
}

inline int pointerSteps(int requested, bool drag) {
#if PULT_NPP_FIRMWARE
    return int(npp_fw_pointer_steps(requested < 0 ? 0 : requested, drag));
#else
    return drag ? 12 : (requested < 1 ? 1 : (requested > 100 ? 100 : requested));
#endif
}

inline int pointerReportCount(int dx, int dy) {
    const uint64_t x = dx < 0 ? uint64_t(-int64_t(dx)) : uint64_t(dx);
    const uint64_t y = dy < 0 ? uint64_t(-int64_t(dy)) : uint64_t(dy);
    const uint64_t distance = x > y ? x : y;
    if (distance > 4096) return -1;
#if PULT_NPP_FIRMWARE
    return int(npp_fw_pointer_report_count(distance));
#else
    return int((distance + 126) / 127);
#endif
}

inline int pointerPosition(int value, int step, int steps) {
    const uint64_t distance = value < 0 ? uint64_t(-int64_t(value)) : uint64_t(value);
    if (distance > 4096 || steps < 1 || steps > 100 || step < 0 || step > steps) return 0;
#if PULT_NPP_FIRMWARE
    const int position = int(npp_fw_pointer_position(distance, uint64_t(step), uint64_t(steps)));
#else
    const int position = int(distance * uint64_t(step) / uint64_t(steps));
#endif
    return value < 0 ? -position : position;
}
}
