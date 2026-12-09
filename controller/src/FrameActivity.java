package app.ruiz.framecontroller;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.LinkAddress;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public final class FrameActivity extends Activity {
    @Override public void onResume() {
        super.onResume();
        LinearLayout layout = page(this);

        heading(layout, "Frame");
        addFrameSettings(layout);

        heading(layout, "Photos");
        addPhotoApp(layout);

        heading(layout, "Schedule");
        addButton(layout, ScheduleText.summary(new ScheduleStore(this).load(), java.util.Locale.getDefault()),
                () -> startActivity(new Intent(this, ScheduleActivity.class)));

        if (checkSelfPermission("android.permission.INJECT_EVENTS") == PackageManager.PERMISSION_GRANTED) {
            heading(layout, "Buttons and gestures");
            if (!keysEnabled()) {
                addButton(layout, "Turn on buttons and gestures",
                        () -> open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
            }
            addKeyToggle(layout, "Star button", "star");
            addKeyToggle(layout, "+ and \u2212 change volume", "volume");
            addKeyToggle(layout, "Swipes in portrait", "portrait");
            addKeyToggle(layout, "Swipes in landscape", "landscape");
            addKeyToggle(layout, "Show swipe direction", FrameKeys.SWIPE_ARROWS);
            addKeyToggle(layout, "Wake when a hand is near", ReachWake.PREFERENCE);
            android.content.SharedPreferences prefs = FrameKeys.preferences(this);
            CheckBox lights = new CheckBox(this);
            lights.setText("Light up buttons when used");
            lights.setChecked(prefs.getInt("light_seconds", FrameLights.DEFAULT_SECONDS) != 0);
            lights.setOnCheckedChangeListener((view, checked) -> {
                int seconds = checked ? FrameLights.DEFAULT_SECONDS : 0;
                prefs.edit().putInt("light_seconds", seconds).apply();
                FrameLights.request(seconds);
            });
            layout.addView(lights);
        }

        heading(layout, "Remote control");
        addLanSettings(layout);

        heading(layout, "More");
        addButton(layout, "Android settings",
                () -> open(new Intent(Settings.ACTION_SETTINGS)));
        addButton(layout, "Date and time",
                () -> open(new Intent(Settings.ACTION_DATE_SETTINGS)));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(layout);
        setContentView(scroll);
        layout.requestFocus();
    }

    static LinearLayout page(Activity activity) {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setFocusableInTouchMode(true);
        int padding = (int) (24 * activity.getResources().getDisplayMetrics().density);
        layout.setPadding(padding, padding / 2, padding, padding);
        return layout;
    }

    static void heading(LinearLayout layout, String name) {
        TextView text = new TextView(layout.getContext());
        text.setText(name);
        text.setTextSize(20);
        text.setPadding(0, (int) (16 * layout.getResources().getDisplayMetrics().density), 0, 0);
        layout.addView(text);
    }

    private boolean keysEnabled() {
        String enabled = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        android.content.ComponentName keys = new android.content.ComponentName(this, FrameKeys.class);
        if (enabled == null) return false;
        for (String entry : enabled.split(":")) {
            if (keys.equals(android.content.ComponentName.unflattenFromString(entry))) return true;
        }
        return false;
    }

    private void addFrameSettings(LinearLayout layout) {
        Button name = new Button(this);
        name.setText("Name: " + FrameName.get(this));
        name.setOnClickListener(view -> editName(name));
        layout.addView(name);

        CheckBox automatic = new CheckBox(this);
        automatic.setText("Automatic brightness");
        automatic.setChecked(FrameBrightness.automatic(this));
        automatic.setOnCheckedChangeListener((view, checked) -> FrameBrightness.setAutomatic(this, checked));
        layout.addView(automatic);
    }

    /** Typing needs a keyboard or mouse; with gestures, use the LAN set_name. */
    private void editName(Button button) {
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setText(FrameName.get(this));
        field.setFilters(new android.text.InputFilter[]{
                new android.text.InputFilter.LengthFilter(FrameName.MAX_LENGTH)});
        new android.app.AlertDialog.Builder(this).setTitle("Frame name").setView(field)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (dialog, which) -> {
                    boolean saved;
                    try {
                        saved = FrameName.set(this, field.getText().toString());
                    } catch (IllegalArgumentException invalid) {
                        saved = false;
                    }
                    if (saved) {
                        button.setText("Name: " + FrameName.get(this));
                    } else {
                        Toast.makeText(this, "Enter a name up to " + FrameName.MAX_LENGTH
                                + " characters.", Toast.LENGTH_SHORT).show();
                    }
                }).show();
    }

    private void addLanSettings(LinearLayout layout) {
        android.content.SharedPreferences prefs = FrameLan.prefs(this);
        CheckBox enable = new CheckBox(this);
        enable.setText("Remote control on home Wi-Fi");
        enable.setChecked(prefs.getBoolean("enabled", false));
        enable.setOnCheckedChangeListener((view, checked) -> {
            prefs.edit().putBoolean("enabled", checked).apply();
            FrameLan.sync(this);
        });
        layout.addView(enable);
        addButton(layout, "Pair a phone or computer", () -> {
            LinkAddress link = FrameLan.wifi(this);
            if (!enable.isChecked() || link == null) {
                Toast.makeText(this, "Turn on remote control and connect to home Wi-Fi.", Toast.LENGTH_LONG).show();
                return;
            }
            android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                    .setTitle("Pair a phone or computer")
                    .setMessage(link.getAddress().getHostAddress() + ":" + FrameLan.PORT
                            + "\nCode: " + FrameLan.pairingCode() + "\nExpires in two minutes or when used.")
                    .setPositiveButton("Close", null).create();
            dialog.setOnDismissListener(dismissed -> FrameLan.closePairing());
            dialog.show();
            dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        });
        addButton(layout, "Remove paired devices", () -> new android.app.AlertDialog.Builder(this)
                .setMessage("Remove every paired phone and computer?")
                .setNegativeButton("Cancel", null).setPositiveButton("Remove", (dialog, which) -> {
                    FrameLan.closePairing();
                    prefs.edit().clear().putBoolean("enabled", enable.isChecked()).apply();
                }).show());
    }

    private void addKeyToggle(LinearLayout layout, String label, String key) {
        android.content.SharedPreferences prefs = FrameKeys.preferences(this);
        CheckBox box = new CheckBox(this);
        box.setText(label);
        box.setChecked(prefs.getBoolean(key, true));
        box.setOnCheckedChangeListener((view, checked) -> prefs.edit().putBoolean(key, checked).apply());
        layout.addView(box);
    }

    private void addPhotoApp(LinearLayout layout) {
        String label = PhotoApp.label(this);
        addButton(layout, "Photo app: " + label, this::choosePhotoApp);
        Intent launch = PhotoApp.intent(this);
        if (launch != null) {
            addButton(layout, "Show photos", () -> open(launch));
            return;
        }
        String store = "details?id=" + PhotoApp.selected(this);
        addButton(layout, "Get " + label + " from Google Play", () -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://" + store))
                        .setPackage("com.android.vending"));
            } catch (ActivityNotFoundException noPlayStore) {
                open(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/" + store)));
            }
        });
    }

    private void choosePhotoApp() {
        java.util.List<PhotoAppList.Entry> choices = PhotoApp.choices(this);
        String[] labels = new String[choices.size()];
        int checked = -1;
        for (int i = 0; i < labels.length; i++) {
            labels[i] = choices.get(i).label;
            if (PhotoApp.isPackage(this, choices.get(i).packageName)) checked = i;
        }
        new android.app.AlertDialog.Builder(this).setTitle("Photo app")
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    if (!PhotoApp.select(this, choices.get(which).packageName)) {
                        Toast.makeText(this, "Couldn't use that app.", Toast.LENGTH_LONG).show();
                    }
                    recreate();
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException unavailable) {
            Toast.makeText(this, "No app is available for this action.", Toast.LENGTH_LONG).show();
        }
    }

    private void addButton(LinearLayout layout, String name, Runnable action) {
        Button button = new Button(this);
        button.setText(name);
        button.setOnClickListener(view -> action.run());
        layout.addView(button);
    }
}
