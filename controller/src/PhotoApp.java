package app.ruiz.framecontroller;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.util.Log;
import java.util.ArrayList;
import java.util.List;

/**
 * Owns the frame's chosen photo app: every launch path, hardware-key target and
 * LAN status reads it here. Fotoo stays the default so existing frames keep
 * their behavior until someone picks another app.
 */
final class PhotoApp {
    static final String FOTOO = "com.bo.fotoo";
    private static final String TAG = "FrameController";
    private static final String KEY = "package";
    private static volatile String lastLaunch;

    private PhotoApp() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("frame_photo_app", Context.MODE_PRIVATE);
    }

    static String selected(Context context) {
        return prefs(context).getString(KEY, FOTOO);
    }

    /** Saves the choice only if Android can launch that package. */
    static boolean select(Context context, String packageName) {
        return intent(context, packageName) != null
                && prefs(context).edit().putString(KEY, packageName).commit();
    }

    static String label(Context context) {
        String packageName = selected(context);
        PackageManager pm = context.getPackageManager();
        try {
            ApplicationInfo info = pm.getApplicationInfo(packageName, 0);
            return pm.getApplicationLabel(info).toString();
        } catch (PackageManager.NameNotFoundException missing) {
            return FOTOO.equals(packageName) ? "Fotoo" : packageName;
        }
    }

    static boolean installed(Context context) {
        try {
            context.getPackageManager().getApplicationInfo(selected(context), 0);
            return true;
        } catch (PackageManager.NameNotFoundException missing) {
            return false;
        }
    }

    static boolean isPackage(Context context, CharSequence packageName) {
        return packageName != null && selected(context).contentEquals(packageName);
    }

    static List<PhotoAppList.Entry> choices(Context context) {
        PackageManager pm = context.getPackageManager();
        List<PhotoAppList.Entry> launchable = new ArrayList<>();
        for (String category : new String[]{Intent.CATEGORY_LAUNCHER, Intent.CATEGORY_LEANBACK_LAUNCHER}) {
            Intent query = new Intent(Intent.ACTION_MAIN).addCategory(category);
            for (ResolveInfo info : pm.queryIntentActivities(query, 0)) {
                launchable.add(new PhotoAppList.Entry(info.activityInfo.packageName,
                        info.loadLabel(pm).toString()));
            }
        }
        return PhotoAppList.choices(launchable, context.getPackageName());
    }

    static Intent intent(Context context) {
        return intent(context, selected(context));
    }

    private static Intent intent(Context context, String packageName) {
        PackageManager pm = context.getPackageManager();
        Intent launch = pm.getLaunchIntentForPackage(packageName);
        if (launch == null) launch = pm.getLeanbackLaunchIntentForPackage(packageName);
        if (launch == null && FOTOO.equals(packageName)) {
            // Some Fotoo builds expose only their splash activity.
            ComponentName splash = new ComponentName(FOTOO, FOTOO + ".ui.splash.FTSplashActivity");
            try {
                if (pm.getActivityInfo(splash, 0).exported) launch = Intent.makeMainActivity(splash);
            } catch (PackageManager.NameNotFoundException ignored) {
            }
        }
        return launch;
    }

    static String lastLaunch() {
        return lastLaunch;
    }

    static boolean open(Context context) {
        Intent launch = intent(context);
        if (launch == null) {
            lastLaunch = "activity_unavailable";
            Log.w(TAG, "No launch activity for " + selected(context));
            return false;
        }
        try {
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            lastLaunch = "requested";
            return true;
        } catch (RuntimeException error) {
            lastLaunch = "failed";
            Log.e(TAG, "Could not open " + selected(context), error);
            return false;
        }
    }
}
