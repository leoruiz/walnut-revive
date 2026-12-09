package app.ruiz.framecontroller;

public final class FrameBrightnessTest {
    public static void main(String[] args) {
        step(20, 9, 1);
        step(9, 20, -1);
        // From a level between steps, the next step in the swipe's direction.
        step(110, 102, 1);
        step(80, 102, -1);
        // Automatic brightness can sit outside the steps.
        step(9, 3, 1);
        step(9, 3, -1);
        step(235, 255, -1);
        // The ends hold.
        step(235, 235, 1);
        step(9, 9, -1);
        System.out.println("Frame brightness steps passed");
    }

    private static void step(int expected, int current, int direction) {
        int actual = FrameBrightness.next(current, direction);
        if (actual != expected) {
            throw new AssertionError(current + " " + direction + " gave " + actual + ", expected " + expected);
        }
    }
}
