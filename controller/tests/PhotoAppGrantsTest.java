package app.ruiz.framecontroller;

import java.util.Arrays;
import java.util.List;

public final class PhotoAppGrantsTest {
    public static void main(String[] args) {
        String[] fotoo = {
                "android.permission.INTERNET",
                "android.permission.ACCESS_MEDIA_LOCATION",
                "android.permission.READ_PHONE_STATE",
                "android.permission.ACCESS_FINE_LOCATION",
                "android.permission.GET_ACCOUNTS",
                "android.permission.POST_NOTIFICATIONS",
                "android.permission.READ_MEDIA_IMAGES",
                "android.permission.ACCESS_COARSE_LOCATION"};
        expect(Arrays.asList(
                "android.permission.ACCESS_COARSE_LOCATION",
                "android.permission.ACCESS_FINE_LOCATION",
                "android.permission.READ_MEDIA_IMAGES",
                "android.permission.ACCESS_MEDIA_LOCATION"), PhotoAppGrants.missing(fotoo, null));
        expect(Arrays.asList("android.permission.ACCESS_MEDIA_LOCATION"), PhotoAppGrants.missing(fotoo, new String[]{
                "android.permission.ACCESS_COARSE_LOCATION",
                "android.permission.ACCESS_FINE_LOCATION",
                "android.permission.READ_MEDIA_IMAGES"}));
        expect(Arrays.<String>asList(), PhotoAppGrants.missing(null, null));
        System.out.println("Photo app grants passed");
    }

    private static void expect(List<String> expected, List<String> actual) {
        if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + " but got " + actual);
    }
}
