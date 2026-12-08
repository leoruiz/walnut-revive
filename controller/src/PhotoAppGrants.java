package app.ruiz.framecontroller;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The runtime permissions the frame grants its photo app, because nobody can
 * answer Android's prompt on the frame. Location feeds weather; the media
 * permissions let an app show pictures stored on the frame. Phone, account,
 * audio and notification permissions are left to Android.
 */
final class PhotoAppGrants {
    // Media before ACCESS_MEDIA_LOCATION: Android grants it only with storage access.
    static final List<String> GRANTED = Arrays.asList(
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VIDEO",
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.ACCESS_MEDIA_LOCATION");

    private PhotoAppGrants() {}

    /** The listed permissions the app requests but does not hold yet, in grant order. */
    static List<String> missing(String[] requested, String[] held) {
        Set<String> asked = new HashSet<>(Arrays.asList(requested == null ? new String[0] : requested));
        Set<String> has = new HashSet<>(Arrays.asList(held == null ? new String[0] : held));
        List<String> missing = new ArrayList<>();
        for (String permission : GRANTED) {
            if (asked.contains(permission) && !has.contains(permission)) missing.add(permission);
        }
        return missing;
    }
}
