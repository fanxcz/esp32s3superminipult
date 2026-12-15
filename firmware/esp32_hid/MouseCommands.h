#pragma once
#include "HidPointer.h"
#include "PultPolicy.h"
#include <ctype.h>
#include <errno.h>
#include <limits.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>

namespace MouseCommands {

inline bool integer(const char *&input, int &value) {
  if (!input) return false;
  const char *start = input;
  while (isspace(static_cast<unsigned char>(*start))) ++start;
  char *end;
  errno = 0;
  const long parsed = strtol(start, &end, 10);
  if (end == start || errno == ERANGE || parsed < INT_MIN || parsed > INT_MAX
      || (*end && !isspace(static_cast<unsigned char>(*end)))) return false;
  while (isspace(static_cast<unsigned char>(*end))) ++end;
  input = end;
  value = static_cast<int>(parsed);
  return true;
}

inline int clamp(int value, int lower, int upper) {
  return value < lower ? lower : value > upper ? upper : value;
}

inline uint8_t button(const char *name) {
  if (!name || !*name || !strcasecmp(name, "L") || !strcasecmp(name, "LEFT")) return 1;
  if (!strcasecmp(name, "R") || !strcasecmp(name, "RIGHT")) return 2;
  if (!strcasecmp(name, "M") || !strcasecmp(name, "MIDDLE")) return 4;
  if (!strcasecmp(name, "B") || !strcasecmp(name, "BACK")) return 8;
  if (!strcasecmp(name, "F") || !strcasecmp(name, "FORWARD")) return 16;
  return 0;
}

template<class Mouse, class Delay>
const char *run(Mouse &mouse, Delay wait, const char *name, const char *args) {
  bool ok;
  const bool drag = !strcmp(name, "DRAG");
  const bool smooth = !strcmp(name, "MOVE_SMOOTH");
  if (drag || smooth || !strcmp(name, "MOVE")) {
    int x, y, requestedSteps = 1;
    if (!integer(args, x) || !integer(args, y)) return "usage: move <dx> <dy>";
    if (smooth && !integer(args, requestedSteps)) return "usage: move_smooth <dx> <dy> <steps>";
    if (!drag && *args) return "err: unexpected mouse arguments";
    const uint8_t mask = drag ? button(args) : 0;
    if (drag && !mask) return "err: mouse button must be l, m, r, b or f";
    const bool held = drag && mouse.isPressed(mask);
    if (drag && !held && !mouse.press(mask)) return "err: usb mouse report";
    x = PultPolicy::pointerDelta(x);
    y = PultPolicy::pointerDelta(y);
    const int steps = PultPolicy::pointerSteps(requestedSteps, drag);
    int sentX = 0, sentY = 0;
    ok = true;
    for (int i = 1; i <= steps && ok; ++i) {
      const int nextX = PultPolicy::pointerPosition(x, i, steps);
      const int nextY = PultPolicy::pointerPosition(y, i, steps);
      ok = PultPointer::move(nextX - sentX, nextY - sentY, [&](int8_t dx, int8_t dy) {
        return mouse.move(dx, dy, 0);
      });
      sentX = nextX;
      sentY = nextY;
      if (steps > 1) wait(12);
    }
    if (drag && !held) {
      const bool released = mouse.release(mask);
      ok = released && ok;
    }
  } else if (!strcmp(name, "SCROLL")) {
    int amount;
    if (!integer(args, amount) || *args) return "usage: scroll <steps>";
    ok = mouse.move(0, 0, PultPolicy::pointerDelta(amount, true));
  } else if (!strcmp(name, "CLICK") || !strcmp(name, "DCLICK")
             || !strcmp(name, "DOWN") || !strcmp(name, "UP")) {
    const uint8_t mask = button(args);
    if (!mask) return "err: mouse button must be l, m, r, b or f";
    if (!strcmp(name, "DOWN")) ok = mouse.press(mask);
    else if (!strcmp(name, "UP")) ok = mouse.release(mask);
    else {
      ok = mouse.click(mask);
      if (ok && !strcmp(name, "DCLICK")) {
        wait(65);
        ok = mouse.click(mask);
      }
    }
  } else {
    return nullptr;
  }
  return ok ? "ok" : "err: usb mouse report";
}

}
