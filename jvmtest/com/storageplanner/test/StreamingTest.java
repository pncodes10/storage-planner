package com.storageplanner.test;

import com.storageplanner.core.AppItem;
import com.storageplanner.core.Streaming;

import java.util.ArrayList;
import java.util.List;

/** Streaming and music apps with offline downloads: only known apps, only above 500 MB of user data, most first. */
public final class StreamingTest {
    static int pass, fail;
    static void check(String what, boolean ok) { if (ok) pass++; else { fail++; System.out.println("FAIL " + what); } }

    static AppItem app(String pkg, long data, long cache) { AppItem a = new AppItem(pkg, pkg); a.dataBytes = data; a.cacheBytes = cache; return a; }

    public static void main(String[] args) {
        long MB = 1000L * 1000;
        AppItem netflix = app("com.netflix.mediaclient", 4200 * MB, 50 * MB);
        AppItem youtube = app("com.google.android.youtube", 900 * MB, 300 * MB);
        AppItem spotify = app("com.spotify.music", 500 * MB, 0);            // exactly at the limit: not flagged
        AppItem prime = app("com.amazon.avod.thirdpartyclient", 120 * MB, 0);
        AppItem game = app("com.pubg.imobile", 8000 * MB, 0);                // big, but not a streaming app
        List<AppItem> all = new ArrayList<AppItem>();
        all.add(game); all.add(youtube); all.add(spotify); all.add(prime); all.add(netflix);

        List<AppItem> got = Streaming.withDownloads(all);
        check("flags Netflix and YouTube only", got.size() == 2);
        check("most data first", got.size() == 2 && got.get(0) == netflix && got.get(1) == youtube);
        check("500 MB exactly is not flagged", !Streaming.hasDownloads(spotify));
        check("just over 500 MB is flagged", Streaming.hasDownloads(app("com.spotify.music", 500 * MB + 1, 0)));
        check("unknown big app is not flagged", !Streaming.hasDownloads(game));
        check("cache does not count", !Streaming.hasDownloads(app("com.netflix.mediaclient", 100 * MB, 2000 * MB)));
        check("total is the flagged apps' data", Streaming.total(all) == 5100 * MB);
        check("where the downloads are, for known apps", Streaming.where("com.netflix.mediaclient") != null && Streaming.where("com.pubg.imobile") == null);
        check("null-safe", !Streaming.hasDownloads(null) && Streaming.withDownloads(null).isEmpty() && !Streaming.known(null));
        System.out.println(fail == 0 ? "StreamingTest: " + pass + "/" + pass + " checks passed" : "StreamingTest: " + fail + " FAILED");
        if (fail > 0) System.exit(1);
    }
}
