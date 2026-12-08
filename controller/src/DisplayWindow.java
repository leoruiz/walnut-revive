package app.ruiz.framecontroller;

import java.time.LocalTime;

final class DisplayWindow {
    private DisplayWindow() {}

    static boolean isActive(LocalTime now, LocalTime start, LocalTime stop) {
        if (stop.isBefore(start)) {
            return !now.isBefore(start) || now.isBefore(stop);
        }
        return !now.isBefore(start) && now.isBefore(stop);
    }
}
