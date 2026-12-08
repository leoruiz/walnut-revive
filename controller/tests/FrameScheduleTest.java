package app.ruiz.framecontroller;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;

public final class FrameScheduleTest {
    private static FrameSchedule schedule(boolean enabled, String wake, String sleep, int days) {
        return new FrameSchedule(enabled, LocalTime.parse(wake), LocalTime.parse(sleep),
                ZoneId.of("America/Denver"), days);
    }

    private static void next(FrameSchedule schedule, String now, String at, boolean wake) {
        FrameSchedule.Transition next = schedule.nextAfter(Instant.parse(now));
        if (next == null || !next.at.equals(Instant.parse(at)) || next.wake != wake) {
            throw new AssertionError("Wrong transition after " + now);
        }
    }

    public static void main(String[] args) {
        int friday = FrameSchedule.bit(DayOfWeek.FRIDAY);
        FrameSchedule overnight = schedule(true, "22:00", "07:00", friday);
        next(overnight, "2026-12-05T04:59:59Z", "2026-12-05T05:00:00Z", true);
        next(overnight, "2026-12-05T05:00:00Z", "2026-12-05T14:00:00Z", false);
        next(overnight, "2026-12-05T14:00:00Z", "2026-12-12T05:00:00Z", true);
        if (!overnight.isAwakeAt(Instant.parse("2026-12-05T13:59:59Z"))
                || overnight.isAwakeAt(Instant.parse("2026-12-05T14:00:00Z"))) {
            throw new AssertionError("Overnight window did not follow its start day");
        }

        FrameSchedule daily = schedule(true, "07:00", "22:00", FrameSchedule.ALL_DAYS);
        next(daily, "2026-03-08T12:00:00Z", "2026-03-08T13:00:00Z", true);
        next(daily, "2026-11-01T12:00:00Z", "2026-11-01T14:00:00Z", true);

        int sunday = FrameSchedule.bit(DayOfWeek.SUNDAY);
        FrameSchedule gap = schedule(true, "02:30", "04:00", sunday);
        next(gap, "2026-03-08T08:00:00Z", "2026-03-08T09:30:00Z", true);
        FrameSchedule overlap = schedule(true, "01:30", "03:00", sunday);
        next(overlap, "2026-11-01T06:00:00Z", "2026-11-01T07:30:00Z", true);
        next(overlap, "2026-11-01T07:30:00Z", "2026-11-01T10:00:00Z", false);
        if (schedule(false, "07:00", "22:00", 0).nextAfter(Instant.EPOCH) != null) {
            throw new AssertionError("Disabled schedule has a transition");
        }
        invalid("07:00", "07:00", friday);
        invalid("07:00", "22:00", 0);
        System.out.println("Frame schedule tests passed");
    }

    private static void invalid(String wake, String sleep, int days) {
        try {
            schedule(true, wake, sleep, days);
            throw new AssertionError("Invalid schedule accepted");
        } catch (IllegalArgumentException expected) {
        }
    }
}
