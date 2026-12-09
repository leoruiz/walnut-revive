package app.ruiz.framecontroller;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Locale;

public final class ScheduleTextTest {
    private static final ZoneId DENVER = ZoneId.of("America/Denver");

    public static void main(String[] args) {
        // 2026-12-08 is a Tuesday.
        expect("Off", ScheduleText.summary(schedule(false, FrameSchedule.ALL_DAYS), Locale.US));
        expect("Sleep 22:00, wake 07:00 every day",
                ScheduleText.summary(schedule(true, FrameSchedule.ALL_DAYS), Locale.US));
        expect("on weekdays", ScheduleText.days(0x1f, Locale.US));
        expect("on weekends", ScheduleText.days(0x60, Locale.US));
        expect("on Mon, Wed", ScheduleText.days(FrameSchedule.bit(DayOfWeek.MONDAY)
                | FrameSchedule.bit(DayOfWeek.WEDNESDAY), Locale.US));

        FrameSchedule daily = schedule(true, FrameSchedule.ALL_DAYS);
        expect("Next: sleep today at 22:00", ScheduleText.next(daily, at("2026-12-08T20:00"), Locale.US));
        expect("Next: wake tomorrow at 07:00", ScheduleText.next(daily, at("2026-12-08T23:00"), Locale.US));
        expect("Next: wake today at 07:00", ScheduleText.next(daily, at("2026-12-09T01:00"), Locale.US));
        // Wakes only on Fridays: from Tuesday evening the next change is Friday's wake.
        FrameSchedule friday = schedule(true, FrameSchedule.bit(DayOfWeek.FRIDAY));
        expect("Next: wake Friday at 07:00", ScheduleText.next(friday, at("2026-12-08T20:00"), Locale.US));
        expect("No sleep or wake planned",
                ScheduleText.next(schedule(false, FrameSchedule.ALL_DAYS), at("2026-12-08T20:00"), Locale.US));
        System.out.println("Schedule text passed");
    }

    private static FrameSchedule schedule(boolean enabled, int days) {
        return new FrameSchedule(enabled, LocalTime.of(7, 0), LocalTime.of(22, 0), DENVER, days);
    }

    private static Instant at(String local) {
        return java.time.LocalDateTime.parse(local).atZone(DENVER).toInstant();
    }

    private static void expect(String expected, String actual) {
        if (!expected.equals(actual)) throw new AssertionError("expected '" + expected + "' got '" + actual + "'");
    }
}
