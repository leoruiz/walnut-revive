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
    private static final int CONTROL_LIGHT_SECONDS = 60;
    static final String SWIPE_ARROWS = "swipe_arrows";
    private static final long CONTROL_LIGHT_REFRESH_MS = 30_000;
    /** Lets a hand that just held the star to sleep move away before watching starts. */
    private static final long REACH_WAKE_DELAY_MS = 10_000;
    private static volatile FrameKeys active;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable holdStar = () -> FrameAlarm.changePower(this, false);
    private final ControlMode control = new ControlMode();
    private final ControlBorder border = new ControlBorder(this);
    private final GestureFilter gestures = new GestureFilter();
    private final GestureHint hint = new GestureHint(this);
    private ReachWake reach;
    private final Runnable controlIdle = () -> {
        control.leave();
        leftControl(true);
    };
    private final Runnable controlLights = new Runnable() {
        @Override public void run() {
            FrameLights.request(CONTROL_LIGHT_SECONDS);
            handler.postDelayed(this, CONTROL_LIGHT_REFRESH_MS);
        }
    };
    private boolean observingScreen;
    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                reach.stop();
                FrameLights.pulse(context);
                FrameAlarm.used(context);
            } else if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                if (control.active()) {
                    control.leave();
                    leftControl(false);
                }
                FrameLights.request(0);
                FrameAlarm.asleep(context);
                watchForReach();
            }
        }
    };

    /** The photo app installed or updated from Play gets its permissions before it first asks. */
    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            android.net.Uri data = intent.getData();
            if (data != null && PhotoApp.isPackage(context, data.getSchemeSpecificPart())) {
                PhotoApp.grantPermissions(context);
            }
        }
    };

    @Override protected void onServiceConnected() {
        active = this;
        if (reach == null) reach = new ReachWake(this, handler, () -> FrameAlarm.setPower(this, true));
        if (!observingScreen) {
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            registerReceiver(screen, filter, Context.RECEIVER_NOT_EXPORTED);
            IntentFilter added = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
            added.addDataScheme("package");
            registerReceiver(packages, added, Context.RECEIVER_NOT_EXPORTED);
            observingScreen = true;
            // A service that starts while the screen is off never sees SCREEN_OFF.
            if (getSystemService(android.os.PowerManager.class).isInteractive()) FrameLights.pulse(this);
            else watchForReach();
        }
    }

    private void watchForReach() {
        if (preferences(this).getBoolean(ReachWake.PREFERENCE, true)) {
            reach.start(REACH_WAKE_DELAY_MS);
        }
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(holdStar);
        handler.removeCallbacks(controlIdle);
        handler.removeCallbacks(controlLights);
        border.hide();
        hint.hide();
        if (reach != null) reach.stop();
        if (active == this) active = null;
        if (observingScreen) {
            unregisterReceiver(screen);
            unregisterReceiver(packages);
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
        if (service == null || !service.photoAppActive() || service.display() == null) return false;
        FrameAlarm.used(service);
        return service.inject(direction > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT);
    }

    /** A LAN remote key for whatever is in front, as in control mode. */
    static boolean press(String name) {
        int key = remoteKey(name);
        FrameKeys service = active;
        if (service == null || service.display() == null) return false;
        FrameAlarm.used(service);
        return service.remote(key);
    }

    static int remoteKey(String name) {
        switch (name) {
            case "up": return KeyEvent.KEYCODE_DPAD_UP;
            case "down": return KeyEvent.KEYCODE_DPAD_DOWN;
            case "left": return KeyEvent.KEYCODE_DPAD_LEFT;
            case "right": return KeyEvent.KEYCODE_DPAD_RIGHT;
            case "select": return KeyEvent.KEYCODE_DPAD_CENTER;
            case "back": return KeyEvent.KEYCODE_BACK;
            default: throw new IllegalArgumentException("Unknown key " + name);
        }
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
                lightKeys();
                FrameAlarm.used(this);
            }
            if (scan == 255) {
                if (press && prefs.getBoolean("star", true)) {
                    handler.postDelayed(holdStar, HOLD_TO_SLEEP_MS);
                    switch (control.star(event.getEventTime())) {
                        case WAKE: FrameAlarm.setPower(this, true); break;
                        case ENTER: enteredControl(); break;
                        case EXIT: leftControl(true); break;
                    }
                } else if (event.getAction() == KeyEvent.ACTION_UP) {
                    handler.removeCallbacks(holdStar);
                }
                return true;
            }
            if (scan != 114 && scan != 115) return false;
            if (control.active()) {
                if (press) {
                    keepControl();
                    int key = scan == 115 ? KeyEvent.KEYCODE_DPAD_CENTER : KeyEvent.KEYCODE_BACK;
                    handler.post(() -> inject(key));
                }
                return true;
            }
            return !prefs.getBoolean("volume", true);
        }
        if (!"gesture".equals(input.getName()) || scan < 249 || scan > 252) {
            return false;
        }
        Display display = display();
        if (display == null || !press || !gestures.accept(scan, event.getEventTime())) return true;
        FrameKeyMap.Arrow arrow = FrameKeyMap.arrow(scan, display.getRotation());
        // Keys are injected after this handler returns, as LAN keys are; injected from
        // inside it, control-mode arrows were accepted yet left focus stuck.
        if (control.active()) {
            keepControl();
            lightKeys();
            FrameAlarm.used(this);
            hint.show(arrow);
            handler.post(() -> remote(arrowKey(arrow)));
            return true;
        }
        if (prefs.getBoolean(SWIPE_ARROWS, true)) hint.show(arrow);
        if (photoAppActive()) {
            FrameKeyMap.Slideshow action = FrameKeyMap.slideshow(scan, display.getRotation(),
                    prefs.getBoolean("portrait", true), prefs.getBoolean("landscape", true));
            if (action != null) {
                lightKeys();
                FrameAlarm.used(this);
                handler.post(() -> slideshow(action));
            }
        }
        return true;
    }

    private void slideshow(FrameKeyMap.Slideshow action) {
        switch (action) {
            case NEXT: inject(KeyEvent.KEYCODE_DPAD_RIGHT); break;
            case PREVIOUS: inject(KeyEvent.KEYCODE_DPAD_LEFT); break;
            case BRIGHTER: FrameBrightness.step(this, 1); break;
            case DIMMER: FrameBrightness.step(this, -1); break;
        }
    }

    private void enteredControl() {
        Log.i(TAG, "Control mode on");
        handler.removeCallbacks(controlLights);
        controlLights.run();
        border.show();
        keepControl();
    }

    private void keepControl() {
        handler.removeCallbacks(controlIdle);
        handler.postDelayed(controlIdle, ControlMode.IDLE_MS);
    }

    /** Back to the slideshow, whatever screen of the photo app was left open. */
    private void leftControl(boolean screenOn) {
        Log.i(TAG, "Control mode off");
        handler.removeCallbacks(controlIdle);
        handler.removeCallbacks(controlLights);
        border.hide();
        if (screenOn) {
            FrameLights.pulse(this);
            PhotoApp.restart(this);
        }
    }

    private void lightKeys() {
        if (control.active()) {
            FrameLights.request(CONTROL_LIGHT_SECONDS);
        } else {
            FrameLights.pulse(this);
        }
    }

    private static int arrowKey(FrameKeyMap.Arrow arrow) {
        switch (arrow) {
            case UP: return KeyEvent.KEYCODE_DPAD_UP;
            case DOWN: return KeyEvent.KEYCODE_DPAD_DOWN;
            case LEFT: return KeyEvent.KEYCODE_DPAD_LEFT;
            default: return KeyEvent.KEYCODE_DPAD_RIGHT;
        }
    }

    private Display display() {
        Display display = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        return display != null && display.getState() == Display.STATE_ON ? display : null;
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

    /** A control-mode or LAN key; an arrow first selects a control if the screen has none. */
    private boolean remote(int key) {
        boolean arrow = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN
                || key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT;
        return arrow && selectFirstControl() || inject(key);
    }

    private boolean selectFirstControl() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo target = FocusRepair.target(root,
                root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT), NODES);
        return target != null && target.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
    }

    private static final FocusRepair.Tree<AccessibilityNodeInfo> NODES = new FocusRepair.Tree<AccessibilityNodeInfo>() {
        @Override public boolean selectable(AccessibilityNodeInfo node) {
            return node.isFocusable() && node.isEnabled() && node.isVisibleToUser();
        }
        @Override public int count(AccessibilityNodeInfo node) { return node.getChildCount(); }
        @Override public AccessibilityNodeInfo child(AccessibilityNodeInfo node, int index) {
            return node.getChild(index);
        }
    };

    private boolean inject(int key) {
        try {
            Object input = getSystemService(Context.INPUT_SERVICE);
            Method inject = input.getClass().getMethod("injectInputEvent", InputEvent.class, int.class);
            long now = SystemClock.uptimeMillis();
            boolean delivered = true;
            boolean dpad = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN
                    || key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT
                    || key == KeyEvent.KEYCODE_DPAD_CENTER;
            // As a keyboard key, an arrow in a text field goes to the input method,
            // which keeps it for the cursor; a D-pad arrow moves on like a TV remote's.
            int source = dpad ? InputDevice.SOURCE_DPAD : InputDevice.SOURCE_KEYBOARD;
            for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
                KeyEvent event = new KeyEvent(now, now, action, key, 0, 0,
                        -1, 0, 0, source);
                if (!Boolean.TRUE.equals(inject.invoke(input, event, 0))) {
                    Log.w(TAG, "Android did not accept frame key " + key);
                    delivered = false;
                }
            }
            return delivered;
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.e(TAG, "Could not deliver frame key " + key, error);
            return false;
        }
    }
}
