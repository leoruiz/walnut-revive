package app.ruiz.framecontroller;

public final class FrameNameTest {
    public static void main(String[] args) {
        valid("Kitchen", "  Kitchen ");
        valid("Abuela's frame", "Abuela's frame");
        valid(null, "   ");
        valid(null, null);
        valid(null, "Kitchen\nfloor");
        valid(null, letters(FrameName.MAX_LENGTH + 1));
        valid(letters(FrameName.MAX_LENGTH), letters(FrameName.MAX_LENGTH));

        unnamed(true, null);
        unnamed(true, "");
        unnamed(true, "TrebleDroid vanilla");
        unnamed(false, "Kitchen");
        unnamed(false, FrameName.DEFAULT);
        System.out.println("Frame names passed");
    }

    private static String letters(int count) {
        return new String(new char[count]).replace('\0', 'x');
    }

    private static void valid(String expected, String name) {
        String actual = FrameName.valid(name);
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("'" + name + "' gave '" + actual + "'");
        }
    }

    private static void unnamed(boolean expected, String stored) {
        if (FrameName.unnamed(stored, "TrebleDroid vanilla") != expected) {
            throw new AssertionError("Unexpected unnamed result for '" + stored + "'");
        }
    }
}
