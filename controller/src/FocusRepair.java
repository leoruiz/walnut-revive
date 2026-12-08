package app.ruiz.framecontroller;

/**
 * Dialogs such as Android's permission prompt open with nothing selected, and
 * arrow keys then cannot reach their buttons; focus can also rest on a layout
 * that contains the buttons. A remote's arrow first selects the first control.
 */
final class FocusRepair {
    interface Tree<N> {
        /** Focusable, enabled and visible. */
        boolean selectable(N node);
        int count(N node);
        N child(N node, int index);
    }

    private FocusRepair() {}

    /** Null if {@code focused} is already a control; otherwise the first control to select, if any. */
    static <N> N target(N root, N focused, Tree<N> tree) {
        if (focused != null && !containsControl(focused, tree)) return null;
        return root == null ? null : firstControl(root, tree);
    }

    private static <N> N firstControl(N node, Tree<N> tree) {
        for (int i = 0; i < tree.count(node); i++) {
            N child = tree.child(node, i);
            if (child == null) continue;
            N found = firstControl(child, tree);
            if (found != null) return found;
        }
        return tree.selectable(node) ? node : null;
    }

    private static <N> boolean containsControl(N node, Tree<N> tree) {
        for (int i = 0; i < tree.count(node); i++) {
            N child = tree.child(node, i);
            if (child != null && (tree.selectable(child) || containsControl(child, tree))) return true;
        }
        return false;
    }
}
