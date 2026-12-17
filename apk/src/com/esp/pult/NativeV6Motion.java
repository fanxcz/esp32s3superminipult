package com.esp.pult;

/** Gyroscope in rad/s, monotonic nanoseconds. Retain fractional pixels. */
final class NativeV6Motion {
    private long previous;
    private double vx, vy, rx, ry;
    int dx, dy;

    void reset() {
        previous = 0;
        vx = vy = rx = ry = dx = dy = 0;
    }

    private static double rate(double value) {
        double magnitude = Math.min(5.0, Math.abs(value));
        return Math.copySign(Math.max(0, magnitude - 0.025), value);
    }

    void sample(long time, double x, double y, double gain) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(gain)) {
            reset();
            return;
        }
        if (previous == 0 || time <= previous || time - previous > 100_000_000L) {
            reset();
            previous = time;
            return;
        }
        double seconds = (time - previous) / 1e9;
        previous = time;
        double alpha = 1 - Math.exp(-seconds / 0.028);
        vx += alpha * (rate(x) - vx);
        vy += alpha * (rate(y) - vy);
        double scale = 520 * Math.max(0.5, Math.min(3, gain)) * seconds;
        rx += vx * scale;
        ry += vy * scale;
        dx = (int) rx;
        dy = (int) ry;
        rx -= dx;
        ry -= dy;
    }
}
