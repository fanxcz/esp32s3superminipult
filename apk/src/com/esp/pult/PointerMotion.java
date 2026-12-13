package com.esp.pult;

final class PointerMotion {
    private float x, y;
    private float filteredX, filteredY;
    private int axis;

    void clear() {
        x = y = filteredX = filteredY = 0;
        axis = 0;
    }

    void add(float dx, float dy, float sensitivity, boolean stabilize) {
        if (!Float.isFinite(dx) || !Float.isFinite(dy) || !Float.isFinite(sensitivity)) return;
        if (stabilize) {
            // Release the locked axis immediately on a deliberate perpendicular move.
            if ((axis == 1 && Math.abs(dy) > Math.abs(dx)) ||
                    (axis == 2 && Math.abs(dx) > Math.abs(dy))) {
                axis = 0;
                filteredX = filteredY = 0;
            }
            filteredX = 0.6f * dx + 0.4f * filteredX;
            filteredY = 0.6f * dy + 0.4f * filteredY;
            float ax = Math.abs(filteredX), ay = Math.abs(filteredY);
            if (axis == 1 && ay > 0.50f * ax) axis = 0;
            if (axis == 2 && ax > 0.50f * ay) axis = 0;
            if (axis == 0) {
                if (ax > 0 && ay < 0.24f * ax) axis = 1;
                else if (ay > 0 && ax < 0.24f * ay) axis = 2;
            }
            if (axis == 1) dy = 0;
            if (axis == 2) dx = 0;
        }
        x += dx * sensitivity;
        y += dy * sensitivity;
    }

    int takeX() {
        int value = (int) x;
        x -= value;
        return value;
    }

    int takeY() {
        int value = (int) y;
        y -= value;
        return value;
    }
}
