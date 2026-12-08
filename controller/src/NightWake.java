package app.ruiz.framecontroller;

import java.time.Duration;
import java.time.Instant;

/** Ends a wake by hand during the schedule's sleep hours once the frame has been left alone. */
final class NightWake {
    static final Duration IDLE = Duration.ofMinutes(30);

    private NightWake() {}

    /** When the screen should turn off after the last use, or null if it should stay on. */
    static Instant sleepAt(FrameSchedule schedule, Instant lastUse, boolean stayAwake) {
        if (stayAwake || !schedule.enabled || schedule.isAwakeAt(lastUse)) return null;
        Instant at = lastUse.plus(IDLE);
        FrameSchedule.Transition next = schedule.nextAfter(lastUse);
        return next != null && next.wake && !next.at.isAfter(at) ? null : at;
    }
}
