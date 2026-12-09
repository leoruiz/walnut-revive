package app.ruiz.framecontroller;

import android.content.pm.PackageManager;
import android.os.Process;
import android.os.UserHandle;
import android.util.Log;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Grants runtime permissions with the controller's GRANT_RUNTIME_PERMISSIONS. */
final class RuntimeGrant {
    private static final String TAG = "FrameController";

    private RuntimeGrant() {}

    static boolean grant(PackageManager pm, String packageName, String permission) {
        try {
            Method grant = PackageManager.class.getMethod(
                    "grantRuntimePermission", String.class, String.class, UserHandle.class);
            grant.invoke(pm, packageName, permission, Process.myUserHandle());
            return true;
        } catch (InvocationTargetException refused) {
            Log.w(TAG, "Could not grant " + permission + " to " + packageName, refused.getCause());
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.e(TAG, "Could not grant " + permission + " to " + packageName, error);
        }
        return false;
    }
}
