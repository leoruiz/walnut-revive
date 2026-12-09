package app.ruiz.framecontroller;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.LinkAddress;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.Locale;

public final class FrameActivity extends Activity {
    @Override public void onResume() {
        super.onResume();
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setFocusableInTouchMode(true);
        int padding = (int) (24 * getResources().getDisplayMetrics().density);
        layout.setPadding(padding, padding, padding, padding);

        TextView title = new TextView(this);
        title.setText("Frame Controller");
        title.setTextSize(28);
        layout.addView(title);

        addLanSettings(layout);

        addPhotoApp(layout);
        addButton(layout, "Android settings",
                () -> open(new Intent(Settings.ACTION_SETTINGS)));
        addButton(layout, "Date & time settings",
                () -> open(new Intent(Settings.ACTION_DATE_SETTINGS)));
        if (checkSelfPermission("android.permission.INJECT_EVENTS") == PackageManager.PERMISSION_GRANTED) {
            addButton(layout, "Enable Frame Controller hardware keys in Accessibility",
                    () -> open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
            addKeyToggle(layout, "Star: tap for photos, hold to turn off", "star");
            addKeyToggle(layout, "Volume buttons", "volume");
            addKeyToggle(layout, "Portrait gestures", "portrait");
            addKeyToggle(layout, "Landscape gestures", "landscape");
            addKeyToggle(layout, "Show swipe arrows outside control mode", FrameKeys.SWIPE_ARROWS);
            android.content.SharedPreferences prefs = FrameKeys.preferences(this);
            CheckBox lights = new CheckBox(this);
            lights.setText("Light buttons after a press or swipe");
            lights.setChecked(prefs.getInt("light_seconds", FrameLights.DEFAULT_SECONDS) != 0);
            lights.setOnCheckedChangeListener((view, checked) -> {
                int seconds = checked ? FrameLights.DEFAULT_SECONDS : 0;
                prefs.edit().putInt("light_seconds", seconds).apply();
                FrameLights.request(seconds);
            });
            layout.addView(lights);
            addButton(layout, "Light buttons now", () -> FrameLights.request(FrameLights.DEFAULT_SECONDS));
        }
        addScheduleEditor(layout);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(layout);
        setContentView(scroll);
        layout.requestFocus();
    }

    private void addLanSettings(LinearLayout layout) {
        android.content.SharedPreferences prefs = FrameLan.prefs(this);
        CheckBox enable = new CheckBox(this);
        enable.setText("Enable LAN control on private Wi-Fi");
        enable.setChecked(prefs.getBoolean("enabled", false));
        enable.setOnCheckedChangeListener((view, checked) -> {
            prefs.edit().putBoolean("enabled", checked).apply();
            FrameLan.sync(this);
        });
        layout.addView(enable);
        addButton(layout, "Pair a LAN client", () -> {
            LinkAddress link = FrameLan.wifi(this);
            if (!enable.isChecked() || link == null) {
                Toast.makeText(this, "Enable LAN control and connect to private Wi-Fi.", Toast.LENGTH_LONG).show();
                return;
            }
            android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                    .setTitle("Pair a LAN client")
                    .setMessage(link.getAddress().getHostAddress() + ":" + FrameLan.PORT
                            + "\nCode: " + FrameLan.pairingCode() + "\nExpires in two minutes or when used.")
                    .setPositiveButton("Close", null).create();
            dialog.setOnDismissListener(dismissed -> FrameLan.closePairing());
            dialog.show();
            dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        });
        addButton(layout, "Forget paired LAN clients", () -> new android.app.AlertDialog.Builder(this)
                .setMessage("Remove access for every paired LAN client?")
                .setNegativeButton("Cancel", null).setPositiveButton("Forget", (dialog, which) -> {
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

    private void addScheduleEditor(LinearLayout layout) {
        ScheduleStore store = new ScheduleStore(this);
        FrameSchedule saved = store.load();
        TextView preview = new TextView(this);
        preview.setText(schedulePreview(saved));
        layout.addView(preview);
        CheckBox enabled = new CheckBox(this);
        boolean canSchedule = FrameAlarm.available(this);
        enabled.setText(canSchedule ? "Control screen power (turn off the photo app's own schedule)"
                : "Screen power requires the Frame OS system build");
        enabled.setEnabled(canSchedule);
        enabled.setChecked(saved.enabled);
        layout.addView(enabled);
        EditText wake = addField(layout, "Wake (HH:mm)", saved.wake.toString());
        EditText sleep = addField(layout, "Sleep (HH:mm)", saved.sleep.toString());
        EditText zone = addField(layout, "Time zone (e.g. America/Denver)", saved.zone.getId());
        TextView dayHint = new TextView(this);
        dayHint.setText("Select wake days. A sleep time earlier than wake falls on the following day.");
        layout.addView(dayHint);
        CheckBox[] days = new CheckBox[7];
        for (DayOfWeek day : DayOfWeek.values()) {
            CheckBox box = new CheckBox(this);
            box.setText(day.getDisplayName(TextStyle.FULL, Locale.getDefault()));
            box.setChecked((saved.days & FrameSchedule.bit(day)) != 0);
            days[day.ordinal()] = box;
            layout.addView(box);
        }
        addButton(layout, "Save schedule", () -> {
            int mask = 0;
            for (DayOfWeek day : DayOfWeek.values()) {
                if (days[day.ordinal()].isChecked()) {
                    mask |= FrameSchedule.bit(day);
                }
            }
            try {
                FrameSchedule schedule = new FrameSchedule(enabled.isChecked(),
                        parseTime(wake), parseTime(sleep), ZoneId.of(zone.getText().toString().trim()), mask);
                if (store.save(schedule)) {
                    store.setArmed(FrameAlarm.arm(this, schedule, Instant.now()));
                    preview.setText(schedulePreview(schedule));
                    Toast.makeText(this, "Schedule saved.", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Could not save schedule.", Toast.LENGTH_LONG).show();
                }
            } catch (DateTimeException | IllegalArgumentException invalid) {
                Toast.makeText(this, "Use HH:mm, a valid time zone, and distinct times. "
                        + "Select at least one day when enabled.", Toast.LENGTH_LONG).show();
            }
        });
    }

    private static LocalTime parseTime(EditText field) {
        String value = field.getText().toString().trim();
        if (!value.matches("[0-9]{2}:[0-9]{2}")) {
            throw new IllegalArgumentException("Expected HH:mm");
        }
        return LocalTime.parse(value);
    }

    private static String schedulePreview(FrameSchedule schedule) {
        FrameSchedule.Transition next = schedule.nextAfter(Instant.now());
        return (next == null ? "No Frame Controller alarm" : "Next: " + (next.wake ? "wake " : "sleep ")
                + DateTimeFormatter.ofPattern("EEE MMM d HH:mm z").format(next.at.atZone(schedule.zone)));
    }

    private EditText addField(LinearLayout layout, String label, String value) {
        TextView title = new TextView(this);
        title.setText(label);
        layout.addView(title);
        EditText field = new EditText(this);
        int id = android.view.View.generateViewId();
        field.setId(id);
        title.setLabelFor(id);
        field.setSingleLine(true);
        field.setText(value);
        layout.addView(field);
        return field;
    }

    private void addPhotoApp(LinearLayout layout) {
        String label = PhotoApp.label(this);
        addButton(layout, "Photo app: " + label, this::choosePhotoApp);
        Intent launch = PhotoApp.intent(this);
        if (launch != null) {
            addButton(layout, "Open " + label, () -> open(launch));
            return;
        }
        String store = "details?id=" + PhotoApp.selected(this);
        addButton(layout, "Find " + label + " in Google Play", () -> {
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
