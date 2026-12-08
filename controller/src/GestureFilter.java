package app.ruiz.framecontroller;

/**
 * Drops the sensor's report of a hand's return motion: after a swipe it often
 * reports the opposite direction 0.4-1.1 s later. A deliberate reversal must
 * wait 1.2 s; a repeated swipe in the same direction is never dropped.
 */
final class GestureFilter {
    static final long RETURN_MS = 1200;
    private int lastScan;
    private long lastAt;

    boolean accept(int scan, long now) {
        if (lastScan != 0 && lastScan == opposite(scan) && now - lastAt < RETURN_MS) return false;
        lastScan = scan;
        lastAt = now;
        return true;
    }

    private static int opposite(int scan) {
        switch (scan) {
            case 249: return 250;
            case 250: return 249;
            case 251: return 252;
            case 252: return 251;
            default: return 0;
        }
    }
}
