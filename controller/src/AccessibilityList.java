package app.ruiz.framecontroller;

/** Edits Android's colon-separated enabled accessibility services setting. */
final class AccessibilityList {
    static final String KEY_MAPPER = "io.github.sds100.keymapper";

    private AccessibilityList() {}

    /**
     * Returns the setting with {@code service} added, or null when no change is
     * needed: it is already present or Key Mapper owns the buttons.
     */
    static String withService(String enabled, String service) {
        if (enabled == null || enabled.trim().isEmpty()) return service;
        for (String entry : enabled.split(":")) {
            if (entry.equalsIgnoreCase(service) || entry.startsWith(KEY_MAPPER + "/")) return null;
        }
        return enabled + ":" + service;
    }
}
