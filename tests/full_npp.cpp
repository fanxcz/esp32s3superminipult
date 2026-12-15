#include <cassert>
#include <climits>
#include <initializer_list>
#include "PultPolicy.h"
#include "HidPointer.h"
#include "MouseCommands.h"
#include "MouseCommands.h"

int main() {
    const uint8_t packet[] = {3, 0xff, 0xff, 0x00, 0x80, 0xff, 0x7f};
    PultPolicy::MotionFrame frame{};
    assert(PultPolicy::decodeMotionFrame(packet, 7, true, frame));
    assert(frame.id == 65535 && frame.x == -32768 && frame.y == 32767);
    assert(!PultPolicy::decodeMotionFrame(packet, 7, false, frame));
    assert(!PultPolicy::decodeMotionFrame(packet, 6, true, frame));
    assert(!PultPolicy::decodeMotionFrame(packet, 8, true, frame));
    assert(!PultPolicy::decodeMotionFrame(nullptr, 7, true, frame));
    const uint8_t badVersion[] = {2, 0, 0, 0, 0, 0, 0};
    assert(!PultPolicy::decodeMotionFrame(badVersion, 7, true, frame));
    assert(PultPolicy::motionSequenceGap(65535, 0) == 0);
    assert(PultPolicy::motionSequenceGap(65533, 1) == 3);
    using namespace MouseCommands;
    const char* names[] = { "MOVE", "MOVE_SMOOTH", "DRAG", "SCROLL", "CLICK", "DCLICK", "DOWN", "UP" };
    for (unsigned j = 0; j < 8; ++j) assert(command(names[j]) == static_cast<Command>(j + 1));
    for (const char* bad : {"", "move", "MOVE_", "MOVE_SMOOTHX", "MOVE_SMOOT", "OTHER"}) assert(command(bad) == Unknown);
    assert(command(nullptr) == Unknown);
    assert(button(nullptr) == 1 && button("") == 1);
    assert(button("L") == 1 && button("Left") == 1);
    assert(button("R") == 2 && button("RIGHT") == 2);
    assert(button("M") == 4 && button("MiDdLe") == 4);
    assert(button("B") == 8 && button("back") == 8);
    assert(button("F") == 16 && button("FORWARD") == 16);
    for (const char* bad : {"x", "left ", "middleX", "forwardX"}) assert(button(bad) == 0);
    for (const char *s : {"0", "-0", "+0", "  0 ", "00000000000000000000000000000"}) {
        const char *p = s;
        int value = 99;
        assert(MouseCommands::integer(p, value) && value == 0 && !*p);
    }
    const char *p = " -2147483648 +2147483647 42";
    int value = 0;
    assert(MouseCommands::integer(p, value) && value == INT_MIN);
    assert(MouseCommands::integer(p, value) && value == INT_MAX);
    assert(MouseCommands::integer(p, value) && value == 42 && !*p);
    for (const char *s : {"", " ", "+", "-", "2147483648", "-2147483649", "999999999999999999999", "12x", "0x12", "--1"}) {
        const char *cursor = s;
        value = 17;
        assert(!MouseCommands::integer(cursor, value) && cursor == s && value == 17);
    }
    assert(MouseCommands::button(nullptr) == 1);
    assert(MouseCommands::button("") == 1);
    assert(MouseCommands::button("LeFt") == 1);
    assert(MouseCommands::button("r") == 2);
    assert(MouseCommands::button("MIDDLE") == 4);
    assert(MouseCommands::button("back") == 8);
    assert(MouseCommands::button("forward") == 16);
    for (const char *s : {"LEFT ", "X", "FORWARDS", "1", "L R"})
        assert(MouseCommands::button(s) == 0);
    for (int count = -1; count <= 11; ++count)
        assert(PultPolicy::keyboardChordAllowed(count) == (count >= 1 && count <= 10));
    assert(!PultPolicy::keyboardChordAllowed(INT_MAX));
    assert(PultPolicy::gameReportAllowed(-127, 127, 0, 0, 65535));
    assert(!PultPolicy::gameReportAllowed(-128, 0, 0, 0, 0));
    assert(!PultPolicy::gameReportAllowed(0, 128, 0, 0, 0));
    assert(!PultPolicy::gameReportAllowed(0, 0, INT_MIN, 0, 0));
    assert(!PultPolicy::gameReportAllowed(0, 0, 0, INT_MAX, 0));
    assert(!PultPolicy::gameReportAllowed(0, 0, 0, 0, -1));
    assert(!PultPolicy::gameReportAllowed(0, 0, 0, 0, 65536));
    for (int value = -128; value <= 128; ++value) {
        assert(PultPolicy::gameAxisAllowed(value) == (value >= -127 && value <= 127));
    }
    assert(!PultPolicy::gameAxisAllowed(INT_MIN));
    assert(!PultPolicy::gameButtonsAllowed(-1));
    assert(PultPolicy::gameButtonsAllowed(65535));
    assert(!PultPolicy::gameButtonsAllowed(65536));
    assert(!PultPolicy::releaseDue(49, true));
    assert(PultPolicy::releaseDue(50, true));
    assert(!PultPolicy::releaseDue(700, false));
    assert(PultPolicy::releaseDue(701, false));
    assert(!PultPolicy::gameExpired(700) && PultPolicy::gameExpired(701));
    assert(!PultPolicy::pointerExpired(12000) && PultPolicy::pointerExpired(12001));
    assert(PultPolicy::motionLimit() == 4096);
    for (int i = -5000; i <= 5000; ++i) {
        assert(PultPolicy::pointerDelta(i) == (i < -4096 ? -4096 : i > 4096 ? 4096 : i));
        assert(PultPolicy::pointerDelta(i, true) == (i < -127 ? -127 : i > 127 ? 127 : i));
        assert(PultPolicy::pointerSteps(i, false) == (i < 1 ? 1 : i > 100 ? 100 : i));
        assert(PultPolicy::pointerSteps(i, true) == 12);
    }
    assert(PultPolicy::pointerDelta(INT_MIN) == -4096);
    assert(PultPolicy::pointerDelta(INT_MAX, true) == 127);
    assert(PultPolicy::pointerReportCount(INT_MIN, 0) == -1);
    assert(PultPolicy::pointerReportCount(0, INT_MAX) == -1);
    assert(PultPolicy::pointerReportCount(0, 0) == 0);
    assert(PultPolicy::pointerPosition(100, 1, 0) == 0);
    for (int d = -4096; d <= 4096; ++d) {
        int magnitude = d < 0 ? -d : d;
        assert(PultPolicy::pointerReportCount(d, 0) == (magnitude + 126) / 127);
        assert(PultPolicy::pointerReportCount(0, d) == (magnitude + 126) / 127);
        for (int steps : {1, 3, 12, 33, 100}) {
            for (int i : {0, 1, steps / 2, steps})
                assert(PultPolicy::pointerPosition(d, i, steps) == d * i / steps);
        }
    }
    for (int dx : {-4096, -254, -127, -1, 0, 1, 127, 254, 4096}) {
        for (int dy : {-4096, -128, -1, 0, 1, 128, 4096}) {
            int x = 0, y = 0, reports = 0;
            assert(PultPointer::move(dx, dy, [&](int8_t a, int8_t b) {
                assert(a >= -127 && b >= -127);
                x += a; y += b; ++reports; return true;
            }));
            assert(x == dx && y == dy && reports == PultPolicy::pointerReportCount(dx, dy));
        }
    }
    int calls = 0;
    assert(!PultPointer::move(4096, -4096, [&](int8_t, int8_t) { ++calls; return false; }));
    assert(calls == 1);
    assert(!PultPointer::move(INT_MIN, 0, [&](int8_t, int8_t) { ++calls; return true; }));
    assert(calls == 1);
}
