package app.ruiz.framecontroller;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Edits the screen schedule. Nothing changes until Save; Back discards. */
public final class ScheduleActivity extends Activity {
    private static final int MINUTE_STEP = 5;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScheduleStore store = new ScheduleStore(this);
        FrameSchedule saved = store.load();
        LinearLayout layout = FrameActivity.page(this);

        TextView next = new TextView(this);
        next.setText(ScheduleText.next(saved, Instant.now(), Locale.getDefault()));
        layout.addView(next);

        CheckBox enabled = new CheckBox(this);
        boolean canSchedule = FrameAlarm.available(this);
        enabled.setText(canSchedule ? "Sleep on a schedule" : "Needs the Frame OS system image");
        enabled.setEnabled(canSchedule);
        enabled.setChecked(saved.enabled);
        layout.addView(enabled);

        LocalTime[] sleep = {saved.sleep};
        LocalTime[] wake = {saved.wake};
        ZoneId[] zone = {saved.zone};
        Button sleepButton = new Button(this);
        sleepButton.setText("Sleep " + sleep[0]);
        sleepButton.setOnClickListener(view -> pickTime("Sleep", sleep[0], picked -> {
            sleep[0] = picked;
            sleepButton.setText("Sleep " + picked);
        }));
        layout.addView(sleepButton);
        Button wakeButton = new Button(this);
        wakeButton.setText("Wake " + wake[0]);
        wakeButton.setOnClickListener(view -> pickTime("Wake", wake[0], picked -> {
            wake[0] = picked;
            wakeButton.setText("Wake " + picked);
        }));
        layout.addView(wakeButton);

        FrameActivity.heading(layout, "Wake on");
        CheckBox[] days = new CheckBox[7];
        for (DayOfWeek day : DayOfWeek.values()) {
            CheckBox box = new CheckBox(this);
            box.setText(day.getDisplayName(TextStyle.FULL, Locale.getDefault()));
            box.setChecked((saved.days & FrameSchedule.bit(day)) != 0);
            days[day.ordinal()] = box;
            layout.addView(box);
        }

        Button zoneButton = new Button(this);
        zoneButton.setText("Time zone: " + zone[0].getId());
        zoneButton.setOnClickListener(view -> pickZone(zone[0], picked -> {
            zone[0] = picked;
            zoneButton.setText("Time zone: " + picked.getId());
        }));
        layout.addView(zoneButton);

        Button save = new Button(this);
        save.setText("Save");
        save.setOnClickListener(view -> {
            int mask = 0;
            for (DayOfWeek day : DayOfWeek.values()) {
                if (days[day.ordinal()].isChecked()) mask |= FrameSchedule.bit(day);
            }
            FrameSchedule schedule;
            try {
                schedule = new FrameSchedule(enabled.isChecked(), wake[0], sleep[0], zone[0], mask);
            } catch (DateTimeException | IllegalArgumentException invalid) {
                Toast.makeText(this, "Sleep and wake need different times, and at least one day.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            if (!store.save(schedule)) {
                Toast.makeText(this, "Couldn't save the schedule.", Toast.LENGTH_LONG).show();
                return;
            }
            store.setArmed(FrameAlarm.arm(this, schedule, Instant.now()));
            finish();
        });
        layout.addView(save);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(layout);
        setContentView(scroll);
        enabled.requestFocus();
    }

    /** Up/down change a column, left/right switch columns, + saves and − cancels. */
    private void pickTime(String title, LocalTime current, Consumer<LocalTime> picked) {
        NumberPicker hour = clockColumn(24, 1, current.getHour());
        NumberPicker minute = clockColumn(60 / MINUTE_STEP, MINUTE_STEP, current.getMinute() / MINUTE_STEP);
        LinearLayout columns = new LinearLayout(this);
        columns.setGravity(Gravity.CENTER);
        columns.addView(hour);
        TextView colon = new TextView(this);
        colon.setText(":");
        colon.setTextSize(28);
        columns.addView(colon);
        columns.addView(minute);
        Runnable save = () -> picked.accept(LocalTime.of(hour.getValue(), minute.getValue() * MINUTE_STEP));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(title).setView(columns)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (shown, which) -> save.run()).create();
        dialog.setOnKeyListener((shown, key, event) -> {
            // On the Save or Cancel button, keys act on that button instead.
            if (!(dialog.getCurrentFocus() instanceof NumberPicker)) return false;
            NumberPicker column = (NumberPicker) dialog.getCurrentFocus();
            if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
                // NumberPicker's own up/down goes toward the previous value; up should mean later.
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    int count = column.getMaxValue() + 1;
                    int delta = key == KeyEvent.KEYCODE_DPAD_UP ? 1 : -1;
                    column.setValue((column.getValue() + delta + count) % count);
                }
                return true;
            }
            if (key != KeyEvent.KEYCODE_DPAD_CENTER && key != KeyEvent.KEYCODE_ENTER) return false;
            if (event.getAction() == KeyEvent.ACTION_UP) {
                save.run();
                shown.dismiss();
            }
            return true;
        });
        dialog.show();
        hour.requestFocus();
    }

    private NumberPicker clockColumn(int count, int step, int index) {
        NumberPicker column = new NumberPicker(this);
        String[] labels = new String[count];
        for (int i = 0; i < count; i++) labels[i] = String.format(Locale.ROOT, "%02d", i * step);
        column.setMinValue(0);
        column.setMaxValue(count - 1);
        column.setDisplayedValues(labels);
        column.setValue(index);
        column.setWrapSelectorWheel(true);
        // Keeps its number field from taking focus and the arrows.
        column.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        return column;
    }

    private void pickZone(ZoneId current, Consumer<ZoneId> picked) {
        List<String> zones = new ArrayList<>();
        for (String id : ZoneId.getAvailableZoneIds()) {
            if (id.contains("/") && !id.startsWith("Etc/") && !id.startsWith("SystemV/")) zones.add(id);
        }
        if (!zones.contains(current.getId())) zones.add(current.getId());
        Collections.sort(zones);
        new AlertDialog.Builder(this).setTitle("Time zone")
                .setSingleChoiceItems(zones.toArray(new String[0]), zones.indexOf(current.getId()),
                        (dialog, which) -> {
                            picked.accept(ZoneId.of(zones.get(which)));
                            dialog.dismiss();
                        })
                .setNegativeButton("Cancel", null).show();
    }
}
