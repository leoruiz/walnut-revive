package app.ruiz.framecontroller;

import java.util.Arrays;
import java.util.List;

public final class PhotoAppListTest {
    public static void main(String[] args) {
        List<PhotoAppList.Entry> choices = PhotoAppList.choices(Arrays.asList(
                new PhotoAppList.Entry("kr.devdad.picdock", "PicDock"),
                new PhotoAppList.Entry("app.ruiz.framecontroller", "Frame Controller"),
                new PhotoAppList.Entry("com.bo.fotoo", "Fotoo"),
                new PhotoAppList.Entry("com.bo.fotoo", "Fotoo TV"),
                new PhotoAppList.Entry("com.example.unlabeled", " "),
                new PhotoAppList.Entry("com.android.settings", "settings")),
                "app.ruiz.framecontroller");
        String[] expected = {"com.example.unlabeled", "com.bo.fotoo", "kr.devdad.picdock", "com.android.settings"};
        check(choices.size() == expected.length, "controller excluded and packages deduplicated");
        for (int i = 0; i < expected.length; i++) {
            check(expected[i].equals(choices.get(i).packageName), "ordered by label at " + i);
        }
        check("Fotoo".equals(choices.get(1).label), "first label for a package is kept");
        check("com.example.unlabeled".equals(choices.get(0).label), "blank label falls back to package");
        System.out.println("Photo app choices passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
