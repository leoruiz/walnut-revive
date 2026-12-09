package app.ruiz.framecontroller;

import app.ruiz.framecontroller.FrameKeyMap.Arrow;
import app.ruiz.framecontroller.FrameKeyMap.Slideshow;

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

        check(Slideshow.NEXT, 249, 0, true, true);
        check(Slideshow.PREVIOUS, 251, 1, true, true);
        check(Slideshow.NEXT, 252, 1, true, true);
        check(Slideshow.NEXT, 251, 3, true, true);
        check(Slideshow.PREVIOUS, 252, 3, true, true);
        // Up on the screen is brighter in every orientation.
        check(Slideshow.BRIGHTER, 251, 0, true, true);
        check(Slideshow.DIMMER, 252, 0, true, true);
        check(Slideshow.BRIGHTER, 249, 1, true, true);
        check(Slideshow.DIMMER, 249, 3, true, true);
        check(Slideshow.BRIGHTER, 252, 2, true, true);
        check(null, 249, 0, false, true);
        check(null, 251, 0, false, true);
        check(null, 252, 3, true, false);
        check(null, 249, 1, true, false);
        check(null, 253, 0, true, true);
        System.out.println("Frame key mappings passed");
    }

    private static void arrow(Arrow expected, int scan, int rotation) {
        if (expected != FrameKeyMap.arrow(scan, rotation)) {
            throw new AssertionError("Unexpected arrow: scan " + scan + ", rotation " + rotation);
        }
    }

    private static void check(Slideshow expected, int scan, int rotation, boolean portrait, boolean landscape) {
        if (expected != FrameKeyMap.slideshow(scan, rotation, portrait, landscape)) {
            throw new AssertionError("Unexpected mapping: scan " + scan + ", rotation " + rotation);
        }
    }
}
