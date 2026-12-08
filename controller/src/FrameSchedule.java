package app.ruiz.framecontroller;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

final class FrameSchedule {
    static final int ALL_DAYS = 0x7f;
    final boolean enabled;
    final LocalTime wake;
    final LocalTime sleep;
    final ZoneId zone;
    final int days;

    FrameSchedule(boolean enabled, LocalTime wake, LocalTime sleep, ZoneId zone, int days) {
        if (wake.equals(sleep) || (days & ~ALL_DAYS) != 0 || (enabled && days == 0)) {
            throw new IllegalArgumentException("Choose different times and at least one day when enabled.");
        }
        this.enabled = enabled;
        this.wake = wake;
        this.sleep = sleep;
        this.zone = zone;
        this.days = days;
    }

    static int bit(DayOfWeek day) {
        return 1 << (day.getValue() - 1);
    }

    private boolean includes(LocalDate date) {
        return (days & bit(date.getDayOfWeek())) != 0;
    }

    private Instant wakeAt(LocalDate date) {
        return date.atTime(wake).atZone(zone).toInstant();
    }

    private Instant sleepAt(LocalDate date) {
        LocalDate end = sleep.isBefore(wake) ? date.plusDays(1) : date;
        return end.atTime(sleep).atZone(zone).toInstant();
    }

    boolean isAwakeAt(Instant now) {
        if (!enabled) {
            return false;
        }
        LocalDate today = now.atZone(zone).toLocalDate();
        for (LocalDate date : new LocalDate[]{today.minusDays(1), today}) {
            if (includes(date) && !now.isBefore(wakeAt(date)) && now.isBefore(sleepAt(date))) {
                return true;
            }
        }
        return false;
    }

    Transition nextAfter(Instant now) {
        if (!enabled) {
            return null;
        }
        LocalDate first = now.atZone(zone).toLocalDate().minusDays(1);
        Transition next = null;
        for (int i = 0; i <= 15; i++) {
            LocalDate date = first.plusDays(i);
            if (!includes(date)) {
                continue;
            }
            for (Instant at : new Instant[]{wakeAt(date), sleepAt(date)}) {
                if (at.isAfter(now) && (next == null || at.isBefore(next.at))) {
                    boolean before = isAwakeAt(at.minusNanos(1));
                    boolean after = isAwakeAt(at);
                    if (before != after) {
                        next = new Transition(at, after);
                    }
                }
            }
        }
        return next;
    }

    static final class Transition {
        final Instant at;
        final boolean wake;

        Transition(Instant at, boolean wake) {
            this.at = at;
            this.wake = wake;
        }
    }
}
