package app.ruiz.framecontroller;

import app.ruiz.framecontroller.FrameKeyMap.Arrow;

public final class FrameKeyMapTest {
    public static void main(String[] args) {
        // Upright portrait, as measured on frame 002.
        arrow(Arrow.RIGHT, 249, 0);
        arrow(Arrow.LEFT, 250, 0);
        arrow(Arrow.UP, 251, 0);
        arrow(Arrow.DOWN, 252, 0);
        // Landscape, matching the photo directions verified by hand.
        arrow(Arrow.LEFT, 251, 1);
        arrow(Arrow.RIGHT, 252, 1);
        arrow(Arrow.UP, 249, 1);
        arrow(Arrow.DOWN, 250, 1);
        arrow(Arrow.RIGHT, 251, 3);
        arrow(Arrow.LEFT, 252, 3);
        arrow(Arrow.DOWN, 249, 3);
        // Upside down, a hand moving right crosses the sensor the other way.
        arrow(Arrow.RIGHT, 250, 2);
        arrow(Arrow.UP, 252, 2);
        arrow(null, 253, 0);

        check(1, 249, 0, true, true);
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

    private static void arrow(Arrow expected, int scan, int rotation) {
        if (expected != FrameKeyMap.arrow(scan, rotation)) {
            throw new AssertionError("Unexpected arrow: scan " + scan + ", rotation " + rotation);
        }
    }

    private static void check(int expected, int scan, int rotation, boolean portrait, boolean landscape) {
        if (expected != FrameKeyMap.direction(scan, rotation, portrait, landscape)) {
            throw new AssertionError("Unexpected mapping: scan " + scan + ", rotation " + rotation);
        }
    }
}
