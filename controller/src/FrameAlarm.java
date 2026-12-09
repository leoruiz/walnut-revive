package app.ruiz.framecontroller;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import java.time.Instant;

public final class FrameAlarm extends BroadcastReceiver {
    private static final String TAG = "FrameController";
    private static final String TRANSITION = "app.ruiz.framecontroller.TRANSITION";
    private static final String NIGHT_SLEEP = "app.ruiz.framecontroller.NIGHT_SLEEP";

    static boolean available(Context context) {
        return context.checkSelfPermission("android.permission.DEVICE_POWER")
                == PackageManager.PERMISSION_GRANTED
                && context.checkSelfPermission("android.permission.START_ACTIVITIES_FROM_BACKGROUND")
                == PackageManager.PERMISSION_GRANTED
                && context.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }

    static FrameSchedule.Transition arm(Context context, FrameSchedule schedule, Instant now) {
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        FrameSchedule.Transition next = available(context) ? schedule.nextAfter(now) : null;
        PendingIntent event = PendingIntent.getBroadcast(context, 0,
                new Intent(context, FrameAlarm.class).setAction(TRANSITION),
                PendingIntent.FLAG_IMMUTABLE);
        if (next == null) {
            manager.cancel(event);
            return null;
        }
        if (next.wake) {
            manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.at.toEpochMilli(), event);
        } else {
            manager.setExact(AlarmManager.RTC_WAKEUP, next.at.toEpochMilli(), event);
        }
        return next;
    }

    @Override public void onReceive(Context context, Intent event) {
        Instant now = Instant.now();
        ScheduleStore store = new ScheduleStore(context);
        FrameSchedule schedule = store.load();
        String action = event.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            FrameLan.sync(context);
            PhotoApp.grantPermissions(context);
            FrameName.ensure(context);
        }
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            FrameKeys.ensureEnabled(context);
            store.setStayAwake(false);
            clearRestartNap(context);
        }
        if (!available(context)) {
            return;
        }
        if (NIGHT_SLEEP.equals(action)) {
            Instant due = store.nightSleepAt();
            if (due != null && !now.isBefore(due) && !store.stayAwake()
                    && schedule.enabled && !schedule.isAwakeAt(now)) {
                changePower(context, false);
            }
            return;
        }
        if (TRANSITION.equals(action) && !store.isDue(now)) {
            return;
        }
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                && context.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                == PackageManager.PERMISSION_GRANTED) {
            Settings.Secure.putInt(context.getContentResolver(), "doze_enabled", 0);
        }
        store.setArmed(arm(context, schedule, now));
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) return;
        if (Intent.ACTION_BOOT_COMPLETED.equals(action) && FrameHome.isDefault(context)) {
            changePower(context, !schedule.enabled || schedule.isAwakeAt(now));
            return;
        }
        if (schedule.enabled) {
            setPower(context, schedule.isAwakeAt(now));
        } else if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            PhotoApp.open(context);
        }
    }

    static boolean changePower(Context context, boolean wake) {
        PowerManager power = context.getSystemService(PowerManager.class);
        try {
            if (wake) {
                PowerManager.class.getMethod("wakeUp", long.class, int.class, String.class)
                        .invoke(power, SystemClock.uptimeMillis(), 0, TAG);
                used(context);
            } else {
                PowerManager.class.getMethod("goToSleep", long.class)
                        .invoke(power, SystemClock.uptimeMillis());
                asleep(context);
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.e(TAG, "Display action failed", error);
            return false;
        }
    }

    /**
     * SystemUI records whether the screen was off and, on its next start, puts the
     * device back to sleep. Boot power belongs to the schedule instead.
     */
    private static void clearRestartNap(Context context) {
        if (context.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                == PackageManager.PERMISSION_GRANTED) {
            Settings.Secure.putInt(context.getContentResolver(), "restart_nap_after_start", 0);
        }
    }

    static void setPower(Context context, boolean wake) {
        if (changePower(context, wake) && wake) PhotoApp.open(context);
    }

    /** Restarts the idle timer of a wake by hand during the schedule's sleep hours. */
    static void used(Context context) {
        ScheduleStore store = new ScheduleStore(context);
        Instant at = available(context)
                ? NightWake.sleepAt(store.load(), Instant.now(), store.stayAwake()) : null;
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        PendingIntent event = nightSleep(context);
        if (at == null) {
            manager.cancel(event);
        } else {
            manager.setExact(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), event);
        }
        store.setNightSleepAt(at);
    }

    /** The screen went off: a stay-awake request ends with it. */
    static void asleep(Context context) {
        ScheduleStore store = new ScheduleStore(context);
        store.setStayAwake(false);
        store.setNightSleepAt(null);
        context.getSystemService(AlarmManager.class).cancel(nightSleep(context));
    }

    static void setStayAwake(Context context, boolean stay) {
        new ScheduleStore(context).setStayAwake(stay);
        used(context);
    }

    private static PendingIntent nightSleep(Context context) {
        return PendingIntent.getBroadcast(context, 1,
                new Intent(context, FrameAlarm.class).setAction(NIGHT_SLEEP), PendingIntent.FLAG_IMMUTABLE);
    }

    static String lastSleepReason(PowerManager power) {
        try {
            int reason = (Integer) PowerManager.class.getMethod("getLastSleepReason").invoke(power);
            return (String) PowerManager.class.getMethod("sleepReasonToString", int.class)
                    .invoke(null, reason);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return null;
        }
    }
}
