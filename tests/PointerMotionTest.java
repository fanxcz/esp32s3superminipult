package com.esp.pult;

public final class PointerMotionTest {
    public static void main(String[] args) {
        PointerMotion motion = new PointerMotion();
        motion.add(10, 0, 1, false);
        assert motion.takeX() == 10 && motion.takeY() == 0;
        motion.add(0, -12, 1, false);
        assert motion.takeX() == 0 && motion.takeY() == -12;
        motion.add(3, -7, 1, false);
        assert motion.takeX() == 3 && motion.takeY() == -7;
        motion.clear();
        motion.add(0.6f, -0.6f, 1, false);
        assert motion.takeX() == 0 && motion.takeY() == 0;
        motion.add(0.6f, -0.6f, 1, false);
        assert motion.takeX() == 1 && motion.takeY() == -1;
        motion.clear();
        motion.add(20, 0, 1, true);
        assert motion.takeX() == 20 && motion.takeY() == 0;
        motion.add(0, -20, 1, true);
        assert motion.takeX() == 0 && motion.takeY() == -20;
        motion.add(Float.NaN, 1, 1, false);
        assert motion.takeX() == 0 && motion.takeY() == 0;
    }
}
