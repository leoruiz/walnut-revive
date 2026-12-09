package app.ruiz.framecontroller;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Plain-language schedule text for the settings screens. */
final class ScheduleText {
    private static final int WEEKDAYS = 0x1f;

    private ScheduleText() {}

    /** E.g. "Sleep 22:00, wake 07:00 every day". */
    static String summary(FrameSchedule schedule, Locale locale) {
        if (!schedule.enabled) return "Off";
        return "Sleep " + schedule.sleep + ", wake " + schedule.wake + " " + days(schedule.days, locale);
    }

    static String days(int mask, Locale locale) {
        if (mask == FrameSchedule.ALL_DAYS) return "every day";
        if (mask == WEEKDAYS) return "on weekdays";
        if (mask == (FrameSchedule.ALL_DAYS & ~WEEKDAYS)) return "on weekends";
        List<String> names = new ArrayList<>();
        for (DayOfWeek day : DayOfWeek.values()) {
            if ((mask & FrameSchedule.bit(day)) != 0) names.add(day.getDisplayName(TextStyle.SHORT, locale));
        }
        return "on " + String.join(", ", names);
    }

    /** E.g. "Next: sleep today at 22:00", "Next: wake Wednesday at 07:00". */
    static String next(FrameSchedule schedule, Instant now, Locale locale) {
        FrameSchedule.Transition next = schedule.nextAfter(now);
        if (next == null) return "No sleep or wake planned";
        ZonedDateTime at = next.at.atZone(schedule.zone);
        LocalDate today = now.atZone(schedule.zone).toLocalDate();
        String day = at.toLocalDate().equals(today) ? "today"
                : at.toLocalDate().equals(today.plusDays(1)) ? "tomorrow"
                : at.getDayOfWeek().getDisplayName(TextStyle.FULL, locale);
        return "Next: " + (next.wake ? "wake " : "sleep ") + day + " at " + at.toLocalTime();
    }
}
