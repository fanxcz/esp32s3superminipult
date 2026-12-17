package com.esp.pult;

public final class MotionTest {
    private static int travel(int hz) {
        NativeV6Motion motion = new NativeV6Motion();
        int pixels = 0;
        for (int i = 0; i <= hz; i++) {
            motion.sample(1 + i * 1_000_000_000L / hz, 1, -1, 1);
            if (motion.dx != -motion.dy) throw new AssertionError("axis symmetry");
            pixels += motion.dx;
        }
        return pixels;
    }
    public static void main(String[] args) {
        NativeV6Motion motion = new NativeV6Motion();
        for (int i = 1; i < 50; i++) {
            motion.sample(i * 20_000_000L, .019, -.021, 1);
            if (motion.dx != 0 || motion.dy != 0) throw new AssertionError("drift");
        }
        if (travel(50) < 480 || Math.abs(travel(50)-travel(100)) > 5)
            throw new AssertionError("rate-dependent motion");
        motion.sample(2_000_000_000L, 3, 3, 1);
        if (motion.dx != 0) throw new AssertionError("gap");
        motion.sample(2_020_000_000L, 3, 3, 1);
        motion.reset();
        motion.sample(2_040_000_000L, 3, 3, 1);
        if (motion.dx != 0) throw new AssertionError("restart");
    }
}
