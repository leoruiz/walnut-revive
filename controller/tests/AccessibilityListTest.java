package app.ruiz.framecontroller;

public final class AccessibilityListTest {
    private static final String KEYS = "app.ruiz.framecontroller/app.ruiz.framecontroller.FrameKeys";

    public static void main(String[] args) {
        check(KEYS.equals(AccessibilityList.withService(null, KEYS)), "unset setting");
        check(KEYS.equals(AccessibilityList.withService("", KEYS)), "empty setting");
        check(("com.example/.Reader:" + KEYS).equals(AccessibilityList.withService("com.example/.Reader", KEYS)),
                "other services are kept");
        check(AccessibilityList.withService("com.example/.Reader:" + KEYS, KEYS) == null, "already enabled");
        check(AccessibilityList.withService(
                "io.github.sds100.keymapper/io.github.sds100.keymapper.system.accessibility.MyAccessibilityService",
                KEYS) == null, "Key Mapper owns the buttons");
        System.out.println("Accessibility list passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
