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

    enum Slideshow { NEXT, PREVIOUS, BRIGHTER, DIMMER }

    /** What a swipe does in the slideshow, or null if gestures are off for this orientation. */
    static Slideshow slideshow(int scan, int rotation, boolean portrait, boolean landscape) {
        if (!(rotation % 2 == 0 ? portrait : landscape)) return null;
        Arrow arrow = arrow(scan, rotation);
        if (arrow == null) return null;
        switch (arrow) {
            case RIGHT: return Slideshow.NEXT;
            case LEFT: return Slideshow.PREVIOUS;
            case UP: return Slideshow.BRIGHTER;
            default: return Slideshow.DIMMER;
        }
    }
}
