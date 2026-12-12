#pragma once
#include <stdint.h>

namespace PultPointer {

struct Report {
  uint8_t buttons;
  int8_t x;
  int8_t y;
  int8_t wheel;
  int8_t pan;
};
static_assert(sizeof(Report) == 5, "Relative USB mouse report has five bytes");

inline int magnitude(int value) { return value < 0 ? -value : value; }

template<class Emit>
bool move(int dx, int dy, Emit emit) {
  const int largest = magnitude(dx) > magnitude(dy) ? magnitude(dx) : magnitude(dy);
  const int count = (largest + 126) / 127;
  int x = 0, y = 0;
  for (int i = 1; i <= count; ++i) {
    const int nextX = dx * i / count;
    const int nextY = dy * i / count;
    if (!emit(static_cast<int8_t>(nextX - x), static_cast<int8_t>(nextY - y))) return false;
    x = nextX;
    y = nextY;
  }
  return true;
}

}
