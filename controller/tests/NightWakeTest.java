package app.ruiz.framecontroller;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;

public final class NightWakeTest {
    private static final FrameSchedule DAILY = new FrameSchedule(true, LocalTime.parse("07:00"),
            LocalTime.parse("21:00"), ZoneId.of("America/Denver"), FrameSchedule.ALL_DAYS);

    private static void expect(FrameSchedule schedule, String lastUse, boolean stay, String expected) {
        Instant at = NightWake.sleepAt(schedule, Instant.parse(lastUse), stay);
        Instant want = expected == null ? null : Instant.parse(expected);
        if (want == null ? at != null : !want.equals(at)) {
            throw new AssertionError("Night wake after " + lastUse + " ended at " + at);
        }
    }

    public static void main(String[] args) {
        // 21:20 MST: back to sleep 30 minutes after the last use.
        expect(DAILY, "2026-12-08T04:20:00Z", false, "2026-12-08T04:50:00Z");
        // Asked to stay awake.
        expect(DAILY, "2026-12-08T04:20:00Z", true, null);
        // Daytime use is the schedule's business.
        expect(DAILY, "2026-12-07T20:00:00Z", false, null);
        // 06:45 MST: the 07:00 wake comes first, so nothing turns it off.
        expect(DAILY, "2026-12-08T13:45:00Z", false, null);
        // 06:20 MST: still ends at 06:50, before the scheduled wake.
        expect(DAILY, "2026-12-08T13:20:00Z", false, "2026-12-08T13:50:00Z");
        FrameSchedule off = new FrameSchedule(false, DAILY.wake, DAILY.sleep, DAILY.zone, DAILY.days);
        expect(off, "2026-12-08T04:20:00Z", false, null);
    }
}
