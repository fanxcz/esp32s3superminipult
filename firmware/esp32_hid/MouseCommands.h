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
#if PULT_NPP_FIRMWARE
  static_assert(INT_MAX == 2147483647, "N++ parser uses signed 32-bit integers");
  const bool negative = *start == '-';
  if (*start == '+' || negative) ++start;
  const char *end = start;
  uint64_t magnitude = 0;
  while (*end && !isspace(static_cast<unsigned char>(*end))) {
    magnitude = npp_fw_decimal_digit(magnitude, static_cast<unsigned char>(*end), negative);
    if (magnitude > 2147483648ULL) return false;
    ++end;
  }
  if (end == start) return false;
  while (isspace(static_cast<unsigned char>(*end))) ++end;
  input = end;
  value = static_cast<int>(negative ? -int64_t(magnitude) : int64_t(magnitude));
  return true;
#else
  char *end;
  errno = 0;
  const long parsed = strtol(start, &end, 10);
  if (end == start || errno == ERANGE || parsed < INT_MIN || parsed > INT_MAX
      || (*end && !isspace(static_cast<unsigned char>(*end)))) return false;
  while (isspace(static_cast<unsigned char>(*end))) ++end;
  input = end;
  value = static_cast<int>(parsed);
  return true;
#endif
}

inline int clamp(int value, int lower, int upper) {
  return value < lower ? lower : value > upper ? upper : value;
}

enum Command { Unknown, Move, Smooth, Drag, Scroll, Click, DoubleClick, Down, Up };

inline Command command(const char *name) {
  if (!name) return Unknown;
#if PULT_NPP_FIRMWARE
  uint64_t first = 0, tail = 0, length = 0;
  for (; *name; ++name, ++length) {
    if (length >= 11) return Unknown;
    if (length < 8) first = first * 256 + static_cast<unsigned char>(*name);
    else tail = tail * 256 + static_cast<unsigned char>(*name);
  }
  return static_cast<Command>(npp_fw_mouse_command(length, first, tail));
#else
  if (!strcmp(name, "MOVE")) return Move;
  if (!strcmp(name, "MOVE_SMOOTH")) return Smooth;
  if (!strcmp(name, "DRAG")) return Drag;
  if (!strcmp(name, "SCROLL")) return Scroll;
  if (!strcmp(name, "CLICK")) return Click;
  if (!strcmp(name, "DCLICK")) return DoubleClick;
  if (!strcmp(name, "DOWN")) return Down;
  if (!strcmp(name, "UP")) return Up;
  return Unknown;
#endif
}

inline uint8_t button(const char *name) {
#if PULT_NPP_FIRMWARE
  uint64_t word = 0;
  unsigned length = 0;
  if (name) for (; *name; ++name) {
    if (++length > 7) return 0;
    unsigned char c = static_cast<unsigned char>(*name);
    if (c >= 'A' && c <= 'Z') c = static_cast<unsigned char>(c + ('a' - 'A'));
    word = word * 256 + c;
  }
  return static_cast<uint8_t>(npp_fw_mouse_button(word));
#else
#if PULT_NPP_FIRMWARE
  uint64_t word = 0;
  unsigned length = 0;
  if (name) for (; *name; ++name) {
    if (++length > 7) return 0;
    unsigned char c = static_cast<unsigned char>(*name);
    if (c >= 'a' && c <= 'z') c -= 'a' - 'A';
    if (c < 'A' || c > 'Z') return 0;
    word = (word << 8) | c;
  }
  return static_cast<uint8_t>(npp_fw_mouse_button(word));
#else
  if (!name || !*name || !strcasecmp(name, "L") || !strcasecmp(name, "LEFT")) return 1;
  if (!strcasecmp(name, "R") || !strcasecmp(name, "RIGHT")) return 2;
  if (!strcasecmp(name, "M") || !strcasecmp(name, "MIDDLE")) return 4;
  if (!strcasecmp(name, "B") || !strcasecmp(name, "BACK")) return 8;
  if (!strcasecmp(name, "F") || !strcasecmp(name, "FORWARD")) return 16;
  return 0;
#endif
#endif
}

template<class Mouse, class Delay>
const char *run(Mouse &mouse, Delay wait, const char *name, const char *args) {
  bool ok;
  const Command kind = command(name);
  const bool drag = kind == Drag;
  const bool smooth = kind == Smooth;
  if (drag || smooth || kind == Move) {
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
  } else if (kind == Scroll) {
    int amount;
    if (!integer(args, amount) || *args) return "usage: scroll <steps>";
    ok = mouse.move(0, 0, PultPolicy::pointerDelta(amount, true));
  } else if (kind == Click || kind == DoubleClick || kind == Down || kind == Up) {
    const uint8_t mask = button(args);
    if (!mask) return "err: mouse button must be l, m, r, b or f";
    if (kind == Down) ok = mouse.press(mask);
    else if (kind == Up) ok = mouse.release(mask);
    else {
      ok = mouse.click(mask);
      if (ok && kind == DoubleClick) {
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
