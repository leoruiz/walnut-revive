package app.ruiz.framecontroller;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.display.DisplayManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.lang.reflect.Method;

public final class FrameKeys extends AccessibilityService {
    private static final String TAG = "FrameController";
    private static final long HOLD_TO_SLEEP_MS = 1000;
    private static volatile FrameKeys active;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable holdStar = () -> FrameAlarm.changePower(this, false);
    private boolean observingScreen;
    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                FrameLights.pulse(context);
                FrameAlarm.used(context);
            } else if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                FrameLights.request(0);
                FrameAlarm.asleep(context);
            }
        }
    };

    @Override protected void onServiceConnected() {
        active = this;
        if (!observingScreen) {
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            registerReceiver(screen, filter, Context.RECEIVER_NOT_EXPORTED);
            observingScreen = true;
            if (getSystemService(android.os.PowerManager.class).isInteractive()) FrameLights.pulse(this);
        }
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(holdStar);
        if (active == this) active = null;
        if (observingScreen) {
            unregisterReceiver(screen);
            observingScreen = false;
            FrameLights.request(0);
        }
        super.onDestroy();
    }

    static Object foreground() {
        FrameKeys service = active;
        return service == null ? org.json.JSONObject.NULL : service.photoAppActive();
    }

    static boolean navigate(int direction) {
        FrameKeys service = active;
        if (service == null || !service.photoAppActive()) return false;
        Display display = service.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        return display != null && display.getState() == Display.STATE_ON && service.injectArrow(direction);
    }

    /** Re-enables this service at boot unless Key Mapper owns the buttons. */
    static void ensureEnabled(Context context) {
        if (context.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                != PackageManager.PERMISSION_GRANTED) return;
        android.content.ContentResolver settings = context.getContentResolver();
        String service = new android.content.ComponentName(context, FrameKeys.class).flattenToString();
        String updated = AccessibilityList.withService(android.provider.Settings.Secure.getString(
                settings, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), service);
        if (updated == null) return;
        android.provider.Settings.Secure.putString(settings,
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, updated);
        android.provider.Settings.Secure.putInt(settings, android.provider.Settings.Secure.ACCESSIBILITY_ENABLED, 1);
        Log.i(TAG, "Re-enabled hardware keys");
    }

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("frame_keys", Context.MODE_PRIVATE);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() {}

    @Override protected boolean onKeyEvent(KeyEvent event) {
        if (checkSelfPermission("android.permission.INJECT_EVENTS") != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        InputDevice input = event.getDevice();
        if (input == null || input.isVirtual()) {
            return false;
        }
        int scan = event.getScanCode();
        boolean press = event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0;
        SharedPreferences prefs = preferences(this);
        if ("as9061d_key".equals(input.getName())) {
            if (press && (scan == 255 || scan == 114 || scan == 115)) {
                FrameLights.pulse(this);
                FrameAlarm.used(this);
            }
            if (scan == 255) {
                if (press && prefs.getBoolean("star", true)) {
                    FrameAlarm.setPower(this, true);
                    handler.postDelayed(holdStar, HOLD_TO_SLEEP_MS);
                } else if (event.getAction() == KeyEvent.ACTION_UP) {
                    handler.removeCallbacks(holdStar);
                }
                return true;
            }
            return (scan == 114 || scan == 115) && !prefs.getBoolean("volume", true);
        }
        if (!"gesture".equals(input.getName()) || scan < 249 || scan > 252) {
            return false;
        }
        if (press && photoAppActive()) {
            Display display = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
            if (display != null && display.getState() == Display.STATE_ON) {
                int direction = FrameKeyMap.direction(scan, display.getRotation(),
                        prefs.getBoolean("portrait", true), prefs.getBoolean("landscape", true));
                if (direction != 0) {
                    FrameLights.pulse(this);
                    FrameAlarm.used(this);
                    injectArrow(direction);
                }
            }
        }
        return true;
    }

    private boolean photoAppActive() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        try {
            return PhotoApp.isPackage(this, root.getPackageName());
        } finally {
            root.recycle();
        }
    }

    private boolean injectArrow(int direction) {
        try {
            Object input = getSystemService(Context.INPUT_SERVICE);
            Method inject = input.getClass().getMethod("injectInputEvent", InputEvent.class, int.class);
            long now = SystemClock.uptimeMillis();
            int key = direction > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
            boolean delivered = true;
            for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
                KeyEvent event = new KeyEvent(now, now, action, key, 0, 0,
                        -1, 0, 0, InputDevice.SOURCE_KEYBOARD);
                if (!Boolean.TRUE.equals(inject.invoke(input, event, 0))) {
                    Log.w(TAG, "Android did not accept frame arrow");
                    delivered = false;
                }
            }
            return delivered;
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.e(TAG, "Could not deliver frame arrow", error);
            return false;
        }
    }
}
