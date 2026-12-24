package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Video and music apps that keep offline downloads in their own private storage. Android lets no other app see or delete
 * those files, and they are DRM-protected, so they can only be removed inside the app. What the app can see is each
 * app's "User data" (StorageStats data minus cache): for these apps everything else in it (sign-in, settings, small
 * databases) is far below {@link #MIN_DATA_BYTES}, so data above it is almost all downloads.
 */
public final class Streaming {
    private Streaming() {}

    /** User data above this counts as offline downloads (500 MB, as Android's Settings counts megabytes). */
    public static final long MIN_DATA_BYTES = 500L * 1000 * 1000;

    /** Package -> where the downloads are in that app, in words. */
    private static final Map<String, String> WHERE = new HashMap<String, String>();
    static {
        String yt = "You > Downloads";
        String[][] a = {
            {"com.google.android.youtube", yt},
            {"com.google.android.apps.youtube.music", "Library > Downloads"},
            {"com.netflix.mediaclient", "My Netflix > Downloads"},
            {"com.amazon.avod.thirdpartyclient", "My Stuff > Downloads"},
            {"in.startv.hotstar", "Downloads"},
            {"in.startv.hotstaronly", "Downloads"},
            {"com.disney.disneyplus", "Downloads"},
            {"com.jio.media.ondemand", "Downloads"},
            {"com.sonyliv", "Downloads"},
            {"com.graymatrix.did", "Downloads"},
            {"com.mxtech.videoplayer.ad", "Downloads"},
            {"com.spotify.music", "Your Library > Downloaded"},
            {"com.jio.media.jiobeats", "My Library > Downloads"},
            {"com.gaana", "My Music > Downloads"},
            {"com.bsbportal.music", "My Music > Downloaded"},
            {"com.amazon.mp3", "Library > Downloaded"},
            {"com.apple.android.music", "Library > Downloaded"},
            {"com.audible.application", "Library > Device"},
        };
        for (String[] x : a) WHERE.put(x[0], x[1]);
    }

    /** A video or music app known to keep offline downloads. */
    public static boolean known(String pkg) { return pkg != null && WHERE.containsKey(pkg); }

    /** Where the downloads are in the app (for the hint), or null if it is not a known app. */
    public static String where(String pkg) { return pkg == null ? null : WHERE.get(pkg); }

    /** The app's user data is probably mostly offline downloads. */
    public static boolean hasDownloads(AppItem a) { return a != null && known(a.pkg) && a.dataBytes > MIN_DATA_BYTES; }

    /** The apps with offline downloads, most data first. */
    public static List<AppItem> withDownloads(List<AppItem> apps) {
        List<AppItem> out = new ArrayList<AppItem>();
        if (apps != null) for (AppItem a : apps) if (hasDownloads(a)) out.add(a);
        Collections.sort(out, new Comparator<AppItem>() {
            public int compare(AppItem x, AppItem y) { return Long.compare(y.dataBytes, x.dataBytes); }
        });
        return out;
    }

    /** Total user data of those apps. */
    public static long total(List<AppItem> apps) {
        long t = 0;
        for (AppItem a : withDownloads(apps)) t += a.dataBytes;
        return t;
    }
}
