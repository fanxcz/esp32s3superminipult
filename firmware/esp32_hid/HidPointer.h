#pragma once
#include <stdint.h>
#include "PultPolicy.h"

namespace PultPointer {

struct Report {
  uint8_t buttons;
  int8_t x;
  int8_t y;
  int8_t wheel;
  int8_t pan;
};
static_assert(sizeof(Report) == 5, "Relative USB mouse report has five bytes");

template<class Emit>
bool move(int dx, int dy, Emit emit) {
  const int count = PultPolicy::pointerReportCount(dx, dy);
  if (count < 0) return false;
  int x = 0, y = 0;
  for (int i = 1; i <= count; ++i) {
    const int nextX = PultPolicy::pointerPosition(dx, i, count);
    const int nextY = PultPolicy::pointerPosition(dy, i, count);
    if (!emit(static_cast<int8_t>(nextX - x), static_cast<int8_t>(nextY - y))) return false;
    x = nextX;
    y = nextY;
  }
  return true;
}

}
