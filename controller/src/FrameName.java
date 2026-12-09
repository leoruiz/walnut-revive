package app.ruiz.framecontroller;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

/**
 * The name this frame shows on the network and to Bluetooth devices, as Android's
 * own Device name setting stores it. The image's model name stays TrebleDroid's,
 * which Google Play certification depends on.
 */
final class FrameName {
    static final String DEFAULT = "Lenovo Smart Frame";
    static final int MAX_LENGTH = 40;
    private static final String TAG = "FrameController";

    private FrameName() {}

    /** The trimmed name, or null if it is empty, too long or has control characters. */
    static String valid(String name) {
        if (name == null) return null;
        String trimmed = name.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_LENGTH) return null;
        for (int i = 0; i < trimmed.length(); i++) {
            if (Character.isISOControl(trimmed.charAt(i))) return null;
        }
        return trimmed;
    }

    /** Whether a stored name is still the image's generic one rather than a chosen name. */
    static boolean unnamed(String stored, String model) {
        return stored == null || stored.isEmpty() || stored.equals(model);
    }

    static String get(Context context) {
        String stored = Settings.Global.getString(context.getContentResolver(), Settings.Global.DEVICE_NAME);
        return unnamed(stored, Build.MODEL) ? DEFAULT : stored;
    }

    static boolean set(Context context, String name) {
        String chosen = valid(name);
        if (chosen == null) throw new IllegalArgumentException("Invalid frame name");
        if (!Settings.Global.putString(context.getContentResolver(), Settings.Global.DEVICE_NAME, chosen)) {
            return false;
        }
        syncBluetooth(context, chosen);
        return true;
    }

    /** At boot and after an update: name a new frame, and keep Bluetooth in step with the setting. */
    static void ensure(Context context) {
        String stored = Settings.Global.getString(context.getContentResolver(), Settings.Global.DEVICE_NAME);
        if (unnamed(stored, Build.MODEL)) {
            set(context, DEFAULT);
        } else {
            syncBluetooth(context, stored);
        }
    }

    private static void syncBluetooth(Context context, String name) {
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
                && !RuntimeGrant.grant(context.getPackageManager(), context.getPackageName(),
                        Manifest.permission.BLUETOOTH_CONNECT)) {
            return;
        }
        BluetoothAdapter adapter = context.getSystemService(BluetoothManager.class).getAdapter();
        try {
            if (adapter != null && !name.equals(adapter.getName()) && !adapter.setName(name)) {
                Log.w(TAG, "Bluetooth did not take the frame name");
            }
        } catch (SecurityException denied) {
            Log.w(TAG, "Bluetooth name unavailable", denied);
        }
    }
}
