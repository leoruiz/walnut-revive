package app.ruiz.framecontroller;

import android.content.Context;
import android.content.SharedPreferences;
import java.time.LocalTime;
import java.time.Instant;
import java.time.ZoneId;

final class ScheduleStore {
    private final SharedPreferences preferences;

    ScheduleStore(Context context) {
        preferences = context.getSharedPreferences("frame_schedule", Context.MODE_PRIVATE);
    }

    FrameSchedule load() {
        return new FrameSchedule(preferences.getBoolean("controls_power", false),
                LocalTime.parse(preferences.getString("wake", "07:00")),
                LocalTime.parse(preferences.getString("sleep", "22:00")),
                ZoneId.of(preferences.getString("zone", ZoneId.systemDefault().getId())),
                preferences.getInt("days", FrameSchedule.ALL_DAYS));
    }

    boolean save(FrameSchedule schedule) {
        return preferences.edit().putBoolean("controls_power", schedule.enabled)
                .remove("armed_at")
                .putString("wake", schedule.wake.toString())
                .putString("sleep", schedule.sleep.toString())
                .putString("zone", schedule.zone.getId())
                .putInt("days", schedule.days).commit();
    }

    boolean isDue(Instant now) {
        return now.toEpochMilli() >= preferences.getLong("armed_at", Long.MAX_VALUE);
    }

    boolean stayAwake() {
        return preferences.getBoolean("stay_awake", false);
    }

    void setStayAwake(boolean stay) {
        preferences.edit().putBoolean("stay_awake", stay).commit();
    }

    Instant nightSleepAt() {
        long at = preferences.getLong("night_sleep_at", 0);
        return at == 0 ? null : Instant.ofEpochMilli(at);
    }

    void setNightSleepAt(Instant at) {
        preferences.edit().putLong("night_sleep_at", at == null ? 0 : at.toEpochMilli()).apply();
    }

    void setArmed(FrameSchedule.Transition transition) {
        preferences.edit().putLong("armed_at",
                transition == null ? Long.MAX_VALUE : transition.at.toEpochMilli()).apply();
    }
}
