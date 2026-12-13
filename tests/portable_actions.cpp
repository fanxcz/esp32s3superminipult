#include <cassert>
#include "../firmware/portable/PortableActions.h"

int main() {
    PortableAction action{};
    assert(portableAction("move -127 127", action) && action.x == -127 && action.y == 127);
    assert(portableAction("scroll 3", action) && action.x == 3 && action.y == 0);
    assert(portableAction("next", action));
    for (const char* command : {"move -128 0", "move 0 128", "move 0", "move 0  5",
                                "move 999999 0", "move 1 2 extra", "scroll -", "left extra", "shutdown"}) {
        assert(!portableAction(command, action));
    }
    assert(npp_fw_companion_ready(2999) && !npp_fw_companion_ready(3000));
}
