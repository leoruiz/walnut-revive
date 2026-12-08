package app.ruiz.framecontroller;

/** Maps gesture-sensor scan codes to directions on the screen. */
final class FrameKeyMap {
    enum Arrow { UP, RIGHT, DOWN, LEFT }

    private static final Arrow[] CLOCKWISE = Arrow.values();

    private FrameKeyMap() {}

    /** The on-screen direction a hand moved, or null for a code that is not a swipe. */
    static Arrow arrow(int scan, int rotation) {
        int body;
        switch (scan) {
            case 251: body = 0; break;
            case 249: body = 1; break;
            case 252: body = 2; break;
            case 250: body = 3; break;
            default: return null;
        }
        // The codes are fixed to the sensor (directions above are for an upright
        // portrait frame); Display rotations turn the picture counterclockwise.
        return CLOCKWISE[Math.floorMod(body - rotation, 4)];
    }

    /** Photo navigation: 1 next, -1 previous, 0 ignored. */
    static int direction(int scan, int rotation, boolean portrait, boolean landscape) {
        if (!(rotation % 2 == 0 ? portrait : landscape)) return 0;
        Arrow arrow = arrow(scan, rotation);
        return arrow == Arrow.RIGHT ? 1 : arrow == Arrow.LEFT ? -1 : 0;
    }
}
