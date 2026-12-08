package app.ruiz.framecontroller;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserManager;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.time.Instant;

/**
 * Direct-boot aware so it is Home before the user unlocks, replacing Settings'
 * FallbackHome. Until unlock it shows nothing and must not touch credential
 * storage (the schedule and photo app choice) or start the photo app, which
 * is normally not direct-boot aware.
 *
 * Its two controls are the only way out when the photo app is stuck, so they
 * are never removed. After Home requests the photo app they wait
 * CONTROLS_DELAY_MS, because the app normally covers Home first; a failed request or any other Home entry shows
 * them at once. Waiting never delays the launch request itself.
 */
public final class FrameHome extends Activity {
    private static final String LAUNCH_PENDING = "launch_pending";
    private static final long CONTROLS_DELAY_MS = 5000;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable showControls = this::showControls;
    private LinearLayout controls;
    private ImageButton photos;
    private TextView status;
    private boolean launchPending;
    private boolean resumed;
    private BroadcastReceiver unlockReceiver;

    static boolean isDefault(Context context) {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo resolved = context.getPackageManager()
                .resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        return resolved != null && resolved.activityInfo != null
                && context.getPackageName().equals(resolved.activityInfo.packageName)
                && FrameHome.class.getName().equals(resolved.activityInfo.name);
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        // The user unlock recreates this activity; a pending boot launch must survive it.
        launchPending = state == null || state.getBoolean(LAUNCH_PENDING);
        FrameLayout root = new FrameLayout(this);
        status = new TextView(this);
        status.setTextColor(0xCCFFFFFF);
        status.setTextSize(20);
        root.addView(status, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        controls = new LinearLayout(this);
        int padding = dp(16);
        controls.setPadding(padding, padding, padding, padding);
        photos = addIcon("frame_icon_photos", "Open photos", view -> openPhotos());
        addIcon("frame_icon_settings", "Frame settings",
                view -> startActivity(new Intent(this, FrameActivity.class)));
        controls.setVisibility(View.INVISIBLE);
        root.addView(controls, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END));
        setContentView(root);
        if (!isUnlocked()) {
            unlockReceiver = new BroadcastReceiver() {
                @Override public void onReceive(Context context, Intent intent) {
                    onUnlocked();
                }
            };
            registerReceiver(unlockReceiver, new IntentFilter(Intent.ACTION_USER_UNLOCKED));
            // The unlock may have completed between the check and registration.
            if (isUnlocked()) onUnlocked();
        }
    }

    @Override public void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean(LAUNCH_PENDING, launchPending);
    }

    @Override public void onDestroy() {
        stopWaitingForUnlock();
        super.onDestroy();
    }

    @Override public void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        launchPending = true;
    }

    @Override public void onResume() {
        super.onResume();
        resumed = true;
        if (unlockReceiver == null) presentHome();
    }

    @Override public void onPause() {
        resumed = false;
        handler.removeCallbacks(showControls);
        super.onPause();
    }

    private boolean isUnlocked() {
        return getSystemService(UserManager.class).isUserUnlocked();
    }

    private void onUnlocked() {
        if (unlockReceiver == null) return;
        stopWaitingForUnlock();
        if (resumed) presentHome();
    }

    private void stopWaitingForUnlock() {
        if (unlockReceiver == null) return;
        unregisterReceiver(unlockReceiver);
        unlockReceiver = null;
    }

    private void presentHome() {
        handler.removeCallbacks(showControls);
        if (launchPending) {
            launchPending = false;
            FrameSchedule schedule = new ScheduleStore(this).load();
            if ((!schedule.enabled || schedule.isAwakeAt(Instant.now())) && openPhotos()) {
                controls.setVisibility(View.INVISIBLE);
                handler.postDelayed(showControls, CONTROLS_DELAY_MS);
                return;
            }
        }
        showControls();
    }

    private void showControls() {
        if (controls.getVisibility() == View.VISIBLE) return;
        controls.setVisibility(View.VISIBLE);
        photos.requestFocus();
    }

    private boolean openPhotos() {
        boolean opened = PhotoApp.open(this);
        status.setText(opened ? "" : "Couldn't open " + PhotoApp.label(this));
        return opened;
    }

    private ImageButton addIcon(String drawable, String label, View.OnClickListener action) {
        ImageButton button = new ImageButton(this);
        button.setImageResource(resource(drawable));
        button.setBackgroundResource(resource("frame_icon_background"));
        button.setContentDescription(label);
        int padding = dp(14);
        button.setPadding(padding, padding, padding, padding);
        button.setOnClickListener(action);
        controls.addView(button);
        return button;
    }

    // The build links resources without generating R.
    private int resource(String name) {
        return getResources().getIdentifier(name, "drawable", getPackageName());
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }
}
