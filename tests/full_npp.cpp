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
    assert(!PultPolicy::gameExpired(700) && PultPolicy::gameExpired(701));
    assert(!PultPolicy::pointerExpired(12000) && PultPolicy::pointerExpired(12001));
    assert(PultPolicy::motionLimit() == 4096);
}
