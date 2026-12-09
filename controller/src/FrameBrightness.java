package app.ruiz.framecontroller;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;

/** Screen brightness for the settings screen, slideshow swipes and LAN clients. */
final class FrameBrightness {
    private static final String TAG = "FrameController";
    /** Swipe steps within the panel range set by the image (9-235). */
    static final int[] LEVELS = {9, 20, 35, 55, 80, 110, 145, 185, 235};

    private FrameBrightness() {}

    /** The next level up (direction 1) or down (-1) from what is on screen. */
    static int next(int current, int direction) {
        if (direction > 0) {
            for (int level : LEVELS) if (level > current) return level;
            return LEVELS[LEVELS.length - 1];
        }
        for (int i = LEVELS.length - 1; i >= 0; i--) if (LEVELS[i] < current) return LEVELS[i];
        return LEVELS[0];
    }

    static boolean automatic(Context context) {
        return Settings.System.getInt(context.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC;
    }

    static boolean setAutomatic(Context context, boolean automatic) {
        return Settings.System.putInt(context.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                automatic ? Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                        : Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
    }

    /** The user's brightness, 1-255. With automatic brightness, Android treats it as a correction to its curve. */
    static int setting(Context context) {
        return Settings.System.getInt(context.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
    }

    static boolean set(Context context, int value) {
        return Settings.System.putInt(context.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, value);
    }

    /** One swipe step brighter or dimmer than what is on screen now. */
    static boolean step(Context context, int direction) {
        return set(context, next(onScreen(context), direction));
    }

    /** The brightness on screen, 1-255; under automatic brightness it differs from the setting. */
    static int onScreen(Context context) {
        Display display = context.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        if (display != null && automatic(context)) {
            try {
                Object info = Display.class.getMethod("getBrightnessInfo").invoke(display);
                float brightness = info.getClass().getField("brightness").getFloat(info);
                if (brightness >= 0 && brightness <= 1) return Math.round(1 + brightness * 254);
            } catch (ReflectiveOperationException | RuntimeException error) {
                Log.w(TAG, "Current brightness unavailable", error);
            }
        }
        return setting(context);
    }
}
