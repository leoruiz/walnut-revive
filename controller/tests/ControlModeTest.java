package app.ruiz.framecontroller;

import app.ruiz.framecontroller.ControlMode.Star;

public final class ControlModeTest {
    public static void main(String[] args) {
        ControlMode mode = new ControlMode();
        expect(Star.WAKE, mode.star(1_000));
        expect(Star.WAKE, mode.star(1_501));            // too slow for a double press
        expect(Star.ENTER, mode.star(2_000));
        expect(true, mode.active());
        expect(Star.EXIT, mode.star(2_200));
        expect(false, mode.active());
        expect(Star.WAKE, mode.star(2_400));            // the leaving press does not start a double press
        expect(Star.ENTER, mode.star(2_700));
        mode.leave();                                   // timeout or screen off
        expect(Star.WAKE, mode.star(2_800));
        System.out.println("Control mode passed");
    }

    private static void expect(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
