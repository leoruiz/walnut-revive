package app.ruiz.framecontroller;

final class FrameKeyMap {
    private FrameKeyMap() {}

    static int direction(int scan, int rotation, boolean portrait, boolean landscape) {
        if (rotation == 0 || rotation == 2) {
            return !portrait ? 0 : scan == 249 ? 1 : scan == 250 ? -1 : 0;
        }
        if (!landscape || (scan != 251 && scan != 252)) {
            return 0;
        }
        if (rotation == 1) {
            return scan == 251 ? -1 : 1;
        }
        return rotation == 3 ? (scan == 251 ? 1 : -1) : 0;
    }
}
