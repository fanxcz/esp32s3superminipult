#include <cassert>
#include <climits>
#include "PultPolicy.h"

int main() {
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
}
