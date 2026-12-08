package app.ruiz.framecontroller;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Which installed apps the frame may use for photos, independent of Android. */
final class PhotoAppList {
    static final class Entry {
        final String packageName;
        final String label;

        Entry(String packageName, String label) {
            this.packageName = packageName;
            this.label = label == null || label.trim().isEmpty() ? packageName : label.trim();
        }
    }

    private PhotoAppList() {}

    /** One entry per package, excluding the controller itself, ordered by label. */
    static List<Entry> choices(List<Entry> launchable, String self) {
        Map<String, Entry> byPackage = new LinkedHashMap<>();
        for (Entry entry : launchable) {
            if (!entry.packageName.equals(self)) byPackage.putIfAbsent(entry.packageName, entry);
        }
        List<Entry> choices = new ArrayList<>(byPackage.values());
        Collections.sort(choices, (a, b) -> {
            int byLabel = a.label.toLowerCase(Locale.ROOT).compareTo(b.label.toLowerCase(Locale.ROOT));
            return byLabel != 0 ? byLabel : a.packageName.compareTo(b.packageName);
        });
        return choices;
    }
}
