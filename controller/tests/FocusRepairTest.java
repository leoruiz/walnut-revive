package app.ruiz.framecontroller;

import java.util.Arrays;
import java.util.List;

public final class FocusRepairTest {
    static final class View {
        final String name;
        final boolean selectable;
        final List<View> children;

        View(String name, boolean selectable, View... children) {
            this.name = name;
            this.selectable = selectable;
            this.children = Arrays.asList(children);
        }
    }

    static final FocusRepair.Tree<View> TREE = new FocusRepair.Tree<View>() {
        @Override public boolean selectable(View node) { return node.selectable; }
        @Override public int count(View node) { return node.children.size(); }
        @Override public View child(View node, int index) { return node.children.get(index); }
    };

    public static void main(String[] args) {
        // Shape of Android's location prompt: focusable layouts around the buttons.
        View allow = new View("While using the app", true);
        View once = new View("Only this time", true);
        View deny = new View("Don't allow", true);
        View message = new View("Allow Fotoo to access this device's approximate location?", false);
        View dialog = new View("grant_dialog", true, new View("content", false, message), allow, once, deny);
        View root = new View("grant_singleton", true, dialog);

        expect(allow, FocusRepair.target(root, null, TREE));        // nothing selected
        expect(allow, FocusRepair.target(root, root, TREE));        // only the outer layout
        expect(allow, FocusRepair.target(root, dialog, TREE));
        expect(null, FocusRepair.target(root, once, TREE));         // a button: arrows already work
        View slideshow = new View("photo", false);
        expect(null, FocusRepair.target(slideshow, null, TREE));    // nothing to select
        System.out.println("Focus repair passed");
    }

    private static void expect(View expected, View actual) {
        if (expected != actual) {
            throw new AssertionError("Expected " + (expected == null ? null : expected.name)
                    + " but got " + (actual == null ? null : actual.name));
        }
    }
}
