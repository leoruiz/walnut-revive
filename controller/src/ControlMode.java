package app.ruiz.framecontroller;

/** Star presses: a double press enters control mode, and any press leaves it. */
final class ControlMode {
    enum Star { WAKE, ENTER, EXIT }

    static final long DOUBLE_PRESS_MS = 500;
    static final long IDLE_MS = 120_000;
    private boolean active;
    private boolean pending;
    private long pressedAt;

    Star star(long now) {
        if (active) {
            leave();
            return Star.EXIT;
        }
        if (pending && now - pressedAt <= DOUBLE_PRESS_MS) {
            active = true;
            pending = false;
            return Star.ENTER;
        }
        pending = true;
        pressedAt = now;
        return Star.WAKE;
    }

    boolean active() {
        return active;
    }

    void leave() {
        active = false;
        pending = false;
    }
}
