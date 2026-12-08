package app.ruiz.framecontroller;

public final class FrameKeyMapTest {
    public static void main(String[] args) {
        check(1, 249, 0, true, true);
        check(-1, 250, 2, true, true);
        check(-1, 251, 1, true, true);
        check(1, 252, 1, true, true);
        check(1, 251, 3, true, true);
        check(-1, 252, 3, true, true);
        check(0, 251, 0, true, true);
        check(0, 249, 1, true, true);
        check(0, 249, 0, false, true);
        check(0, 252, 3, true, false);
        System.out.println("Frame key mappings passed");
    }

    private static void check(int expected, int scan, int rotation, boolean portrait, boolean landscape) {
        if (expected != FrameKeyMap.direction(scan, rotation, portrait, landscape)) {
            throw new AssertionError("Unexpected mapping: scan " + scan + ", rotation " + rotation);
        }
    }
}
