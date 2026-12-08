package app.ruiz.framecontroller;

import java.time.LocalTime;

public final class DisplayWindowTest {
    private static void check(String now, String start, String stop, boolean expected) {
        boolean active = DisplayWindow.isActive(
                LocalTime.parse(now), LocalTime.parse(start), LocalTime.parse(stop));
        if (active != expected) {
            throw new AssertionError(now + " in " + start + "-" + stop + ": " + active);
        }
    }

    public static void main(String[] args) {
        check("06:59", "07:00", "22:00", false);
        check("07:00", "07:00", "22:00", true);
        check("21:59", "07:00", "22:00", true);
        check("22:00", "07:00", "22:00", false);
        check("22:00", "22:00", "07:00", true);
        check("00:00", "22:00", "07:00", true);
        check("07:00", "22:00", "07:00", false);
        check("07:00", "07:00", "07:00", false);
        System.out.println("Display window tests passed");
    }
}
