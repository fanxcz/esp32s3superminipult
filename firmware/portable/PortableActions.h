#pragma once

#include <cstdint>
#include <cstdlib>
#include <initializer_list>
#include <cstring>

extern "C" bool npp_fw_motion_allowed(std::uint64_t magnitude);
extern "C" bool npp_fw_companion_ready(std::uint64_t elapsed_ms);

struct PortableAction {
    const char* name;
    int x;
    int y;
};

inline bool portableNumber(const char*& cursor, int& value) {
    if (*cursor++ != ' ') return false;
    const char* start = cursor;
    if (*cursor == '-') ++cursor;
    unsigned digits = 0;
    while (*cursor >= '0' && *cursor <= '9' && digits < 3) {
        ++cursor;
        ++digits;
    }
    if (!digits || (*cursor && *cursor != ' ')) return false;
    const long number = std::strtol(start, nullptr, 10);
    if (!npp_fw_motion_allowed(number < 0 ? -number : number)) return false;
    value = static_cast<int>(number);
    return true;
}

inline bool portableAction(const char* line, PortableAction& action) {
    for (const char* command : {"left", "right", "next", "previous", "escape"}) {
        if (std::strcmp(line, command) == 0) {
            action = {command, 0, 0};
            return true;
        }
    }
    if (std::strncmp(line, "move ", 5) == 0) {
        const char* cursor = line + 4;
        action.name = "move";
        return portableNumber(cursor, action.x) && portableNumber(cursor, action.y) && !*cursor;
    }
    if (std::strncmp(line, "scroll ", 7) == 0) {
        const char* cursor = line + 6;
        action.name = "scroll";
        action.y = 0;
        return portableNumber(cursor, action.x) && !*cursor;
    }
    return false;
}
