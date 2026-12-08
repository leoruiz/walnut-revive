package app.ruiz.framecontroller;

public final class GestureFilterTest {
    public static void main(String[] args) {
        GestureFilter filter = new GestureFilter();
        expect(true, filter.accept(250, 1_406_680));
        expect(false, filter.accept(249, 1_407_080));   // return motion 0.4 s later
        expect(true, filter.accept(250, 1_407_300));    // repeated swipe
        expect(false, filter.accept(249, 1_408_000));   // the window restarts at the accepted swipe
        expect(false, filter.accept(249, 1_408_400));   // late return motion 1.1 s later
        expect(true, filter.accept(249, 1_408_500));    // deliberate reversal at the window edge
        expect(true, filter.accept(252, 1_408_600));    // the other axis is not a return
        expect(false, filter.accept(251, 1_409_500));   // control-mode return 0.9 s later
        expect(true, filter.accept(251, 1_409_800));
        System.out.println("Gesture filter passed");
    }

    private static void expect(boolean expected, boolean actual) {
        if (expected != actual) throw new AssertionError("Expected " + expected);
    }
}
