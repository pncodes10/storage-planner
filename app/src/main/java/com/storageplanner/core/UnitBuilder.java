package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Stage 2: turn scan results into decision units with options (port of the prototype's actions.py). */
public final class UnitBuilder {

    // thresholds fixed in the research prototype (not tuned per device)
    public static final double ARCHIVE_IDLE_DAYS = 60, UNINSTALL_IDLE_DAYS = 120;
    public static final double BLUR_REL = 0.25;
    public static final int NEAR_DUP_BITS = 10, SENT_MATCH_BITS = 8;
    public static final long BURST_WINDOW_MS = 10 * 60 * 1000L;
    static final long DAY = 86400000L;
    /** An app's cache below 1 MB is not worth a trip to Android's settings: it is not in the plan. */
    public static final long MIN_CACHE = 1000000;
    public static final double OLD_DOWNLOAD_DAYS = 180; public static final long OLD_DOWNLOAD_MIN = 1000000;

    public static final class Detections {
        public final Map<String, String> duplicateOf = new LinkedHashMap<String, String>();
        public final Map<String, String> burstExtraOf = new LinkedHashMap<String, String>();
        public final List<String> blurry = new ArrayList<String>();
        public final Map<String, String> sentCopyOf = new LinkedHashMap<String, String>();
        /** Installers of apps that are not on the phone: extra -> the one that stays; and every one that stays. */
        public final Map<String, String> installerExtraOf = new LinkedHashMap<String, String>();
        public final java.util.Set<String> installerKept = new java.util.HashSet<String>();
        public int duplicateGroups, burstGroups;
        /** Smaller copies a clean-up made, with the original still there: copy -> original (SmallCopies). They are compared with nothing. */
        public final Map<String, FileItem> smallCopyOf = new java.util.HashMap<String, FileItem>();
        /**
         * Similar shots not decided yet (a paused analysis): photos of the same moment are still to be analysed, and the
         * best one may be among them. The analysed shots of each group (paths), and how many shots near it are not analysed.
         */
        public final List<List<String>> waiting = new ArrayList<List<String>>();
        public final List<Integer> waitingMissing = new ArrayList<Integer>();
    }

    public final List<Unit> units = new ArrayList<Unit>();
    public final Detections det = new Detections();

    /** With the built-in rules (what the app does today). */
    public UnitBuilder(Scanner.Result r, Estimates est, int sdk) { this(r, est, sdk, RuleSet.defaults()); }

    public UnitBuilder(Scanner.Result r, Estimates est, int sdk, RuleSet rules) {
        long now = r.now;
        det.smallCopyOf.putAll(SmallCopies.of(r.files));
        final List<FileItem> files = SmallCopies.without(r.files);          // everything that is compared with other files

        // ---------------- apps
        for (AppItem a : r.apps) {
            if (a.cacheBytes >= MIN_CACHE) {
                Unit cu = Unit.forCache(a);
                cu.add(new Option("clear_cache", Techniques.CACHE, a.cacheBytes, Option.R0, true,
                        "Cache of " + a.label + " (rebuilt automatically)"));
                units.add(cu);
            }
            if (a.isSystem || !a.hasLauncher || a.isEssential) continue;
            double idle = a.idleDays(now);
            String idleWords = a.label + (a.neverOpened() ? " was never opened, as far as Android knows; "
                    : a.lastUsed <= 0 ? " was installed " + Math.round(idle) + (Math.round(idle) == 1 ? " day" : " days") + " ago, and Android has no record of it being opened; " : " unused " + Math.round(idle) + " days; ");
            Unit u = Unit.forApp(a);
            if (sdk >= 35 && idle >= ARCHIVE_IDLE_DAYS)
                u.add(new Option("archive_app", Techniques.ARCHIVE, a.codeBytes, Option.R1, true,
                        idleWords + "archiving keeps its data, reinstalls on tap"));
            if (idle >= UNINSTALL_IDLE_DAYS && (a.isGame || sdk < 35))
                u.add(new Option("uninstall_app", a.isGame ? Techniques.UNINSTALL_GAMES : Techniques.UNINSTALL_APPS,
                        a.codeBytes + a.dataBytes, Option.R4, true,
                        idleWords + "removes the app and its data"));
            if (!u.options.isEmpty()) units.add(u);
        }

        // ---------------- exact duplicates (keep the copy in the most canonical place)
        final List<String> prio = Arrays.asList("camera", "screenshot", "document", "music", "movies", "pictures",
                "download", "wa_doc", "wa_image", "wa_video", "telegram", "wa_sent", "wa_sent_video");
        Map<String, List<FileItem>> bySha = new HashMap<String, List<FileItem>>();
        for (FileItem f : files) if (f.sha256 != null) {
            List<FileItem> l = bySha.get(f.sha256);
            if (l == null) { l = new ArrayList<FileItem>(); bySha.put(f.sha256, l); }
            l.add(f);
        }
        for (List<FileItem> g : bySha.values()) {
            if (g.size() < 2) continue;
            Collections.sort(g, new Comparator<FileItem>() {
                public int compare(FileItem a, FileItem b) {
                    int pa = prio.indexOf(a.area), pb = prio.indexOf(b.area);
                    if (pa < 0) pa = leaving(a) ? 100 : 99; if (pb < 0) pb = leaving(b) ? 100 : 99;
                    if (pa != pb) return pa - pb;
                    if (a.rel.length() != b.rel.length()) return a.rel.length() - b.rel.length();
                    return a.rel.compareTo(b.rel);
                }
            });
            det.duplicateGroups++;
            for (int i = 1; i < g.size(); i++) det.duplicateOf.put(g.get(i).rel, g.get(0).rel);
        }

        // ---------------- installers of apps that are not on the phone: one of each app stays, the highest version (then the
        // newest file). Never a file that goes as an exact copy or for the folder it is in: the one that stays gets no delete at all
        java.util.Set<String> here = new java.util.HashSet<String>();
        for (AppItem a : r.apps) here.add(a.pkg);
        Map<String, List<FileItem>> byApp = new LinkedHashMap<String, List<FileItem>>();
        for (FileItem f : r.files) {
            if (f.apkPackage == null || f.size == 0 || here.contains(f.apkPackage) || leaving(f) || det.duplicateOf.containsKey(f.rel)) continue;
            List<FileItem> l = byApp.get(f.apkPackage);
            if (l == null) { l = new ArrayList<FileItem>(); byApp.put(f.apkPackage, l); }
            l.add(f);
        }
        for (List<FileItem> l : byApp.values()) {
            FileItem kept = Collections.min(l, new Comparator<FileItem>() {
                public int compare(FileItem a, FileItem b) {
                    if (a.apkVersion != b.apkVersion) return a.apkVersion > b.apkVersion ? -1 : 1;
                    if (a.mtime != b.mtime) return a.mtime > b.mtime ? -1 : 1;
                    return a.rel.compareTo(b.rel);
                }
            });
            det.installerKept.add(kept.rel);
            for (FileItem f : l) if (f != kept) det.installerExtraOf.put(f.rel, kept.rel);
        }

        // ---------------- bursts (near-duplicates taken within minutes) and blur, camera photos only
        List<FileItem> cam = cameraPhotos(files);
        long[] pendingCam = pendingCameraTimes(files);
        for (List<FileItem> c : burstClusters(files)) {
            int missing = pendingNear(c, pendingCam);
            if (missing > 0) {                                  // a better shot may still come: decide nothing yet
                List<String> rels = new ArrayList<String>();
                for (FileItem f : c) rels.add(f.rel);
                det.waiting.add(rels); det.waitingMissing.add(missing);
                continue;
            }
            det.burstGroups++;
            FileItem keeper = bestShot(c);
            for (FileItem f : c) if (f != keeper) det.burstExtraOf.put(f.rel, keeper.rel);
        }
        if (!cam.isEmpty()) {
            double[] s = new double[cam.size()];
            for (int i = 0; i < s.length; i++) s[i] = cam.get(i).sharp;
            Arrays.sort(s);
            double med = s[s.length / 2];
            for (FileItem f : cam)
                if (f.sharp < BLUR_REL * med && !det.burstExtraOf.containsKey(f.rel) && pendingNear(f.mtime, f.mtime, pendingCam) == 0)
                    det.blurry.add(f.rel);
        }

        // ---------------- WhatsApp "Sent" copies of photos still in the camera roll
        for (FileItem s : files) {
            if (!s.area.equals("wa_sent") || s.pending || !s.hasPhash || s.height == 0) continue;
            double ar = (double) s.width / s.height;
            for (FileItem c : cam) {
                if (c.height == 0 || det.burstExtraOf.containsKey(c.rel) || det.blurry.contains(c.rel)) continue;
                if (Math.abs((double) c.width / c.height - ar) < 0.02 && ImageFeatures.hamming(c.phash, s.phash) <= SENT_MATCH_BITS) {
                    det.sentCopyOf.put(s.rel, c.rel); break;
                }
            }
        }
        // ---------------- and of camera videos (same length, same middle frame; VideoCheck)
        VideoCheck.sentCopies(files, det.sentCopyOf);

        // ---------------- per-file units: the file's tags, then the rules (BuiltInRules plus the user's own, see RuleSet)
        // Apps and app caches above stay hard-coded; rules are for files only.
        java.util.Set<String> keepers = new java.util.HashSet<String>();
        keepers.addAll(det.duplicateOf.values()); keepers.addAll(det.burstExtraOf.values()); keepers.addAll(det.sentCopyOf.values()); keepers.addAll(det.installerKept);
        Tags.Context tctx = Tags.context(r, det);
        RuleSet.Compiled compiled = rules.compile();
        for (FileItem f : r.files) {
            if (f.pending) continue;                          // not analysed yet: no suggestion until it is
            Unit u = Unit.forFile(f);
            u.smallCopyOf = det.smallCopyOf.get(f.rel);
            if (u.smallCopyOf != null) { units.add(u); continue; }          // it belongs to its original: no suggestion of its own
            compiled.apply(u, f, Tags.of(f, tctx, now), tctx, est, now);
            if (!u.options.isEmpty()) units.add(u);
            else if (keepers.contains(f.rel) || f.category != null) units.add(u);   // no options, but the user may pick it for deletion
        }
    }

    /** Whether a file is in a folder whose files go for being there (trash, temp, chat status, a phone-transfer copy...) or belong to an app. */
    private static boolean leaving(FileItem f) { return Scanner.NO_DEDUP.contains(f.area) || "transfer_backup".equals(f.area); }

    /** Camera photos with features, oldest first (the burst search input). */
    static List<FileItem> cameraPhotos(List<FileItem> files) {
        List<FileItem> cam = new ArrayList<FileItem>();
        for (FileItem f : SmallCopies.without(files)) if ("camera".equals(f.area) && !f.pending && f.hasPhash && f.sharp >= 0) cam.add(f);
        Collections.sort(cam, new Comparator<FileItem>() {
            public int compare(FileItem a, FileItem b) { return a.mtime < b.mtime ? -1 : a.mtime > b.mtime ? 1 : a.rel.compareTo(b.rel); }
        });
        return cam;
    }

    /** When the camera photos not analysed yet were taken (mtime), sorted; empty after a full analysis. */
    public static long[] pendingCameraTimes(List<FileItem> all) {
        List<FileItem> files = SmallCopies.without(all);
        int n = 0;
        for (FileItem f : files) if (f.pending && "camera".equals(f.area) && Tags.IMAGE.equals(Tags.kind(f))) n++;
        long[] t = new long[n];
        n = 0;
        for (FileItem f : files) if (f.pending && "camera".equals(f.area) && Tags.IMAGE.equals(Tags.kind(f))) t[n++] = f.mtime;
        Arrays.sort(t);
        return t;
    }

    /** How many camera photos not analysed yet were taken within BURST_WINDOW_MS of this group of shots. */
    public static int pendingNear(List<FileItem> c, long[] pendingCam) {
        long lo = Long.MAX_VALUE, hi = Long.MIN_VALUE;
        for (FileItem f : c) { lo = Math.min(lo, f.mtime); hi = Math.max(hi, f.mtime); }
        return pendingNear(lo, hi, pendingCam);
    }

    static int pendingNear(long lo, long hi, long[] pendingCam) {
        if (pendingCam.length == 0) return 0;
        int i = Arrays.binarySearch(pendingCam, lo - BURST_WINDOW_MS);
        if (i < 0) i = -i - 1;
        while (i > 0 && pendingCam[i - 1] >= lo - BURST_WINDOW_MS) i--;
        int n = 0;
        for (; i < pendingCam.length && pendingCam[i] <= hi + BURST_WINDOW_MS; i++) n++;
        return n;
    }

    /** Groups of near-identical camera shots taken within minutes of each other (2+ photos each). */
    public static List<List<FileItem>> burstClusters(List<FileItem> files) {
        List<FileItem> cam = cameraPhotos(files);
        int[] parent = new int[cam.size()];
        for (int i = 0; i < parent.length; i++) parent[i] = i;
        for (int i = 0; i < cam.size(); i++) {
            FileItem a = cam.get(i);
            for (int j = i + 1; j < cam.size() && cam.get(j).mtime - a.mtime <= BURST_WINDOW_MS; j++) {
                FileItem b = cam.get(j);
                if (a.width == b.width && a.height == b.height && ImageFeatures.hamming(a.phash, b.phash) <= NEAR_DUP_BITS)
                    parent[find(parent, i)] = find(parent, j);
            }
        }
        Map<Integer, List<FileItem>> clusters = new LinkedHashMap<Integer, List<FileItem>>();
        for (int i = 0; i < cam.size(); i++) {
            int root = find(parent, i);
            List<FileItem> l = clusters.get(root);
            if (l == null) { l = new ArrayList<FileItem>(); clusters.put(root, l); }
            l.add(cam.get(i));
        }
        List<List<FileItem>> out = new ArrayList<List<FileItem>>();
        for (List<FileItem> c : clusters.values()) if (c.size() >= 2) out.add(c);
        return out;
    }

    /** The shot to keep: best by PhotoQuality (eyes, faces, sharpness, light) when measured, else the sharpest. */
    public static FileItem bestShot(List<FileItem> c) {
        boolean measured = true;
        for (FileItem f : c) if (f.quality == null) { measured = false; break; }
        if (measured) {
            List<PhotoQuality.Q> qs = new ArrayList<PhotoQuality.Q>();
            for (FileItem f : c) qs.add(f.quality);
            return c.get(PhotoQuality.best(qs));
        }
        FileItem keeper = c.get(0);
        for (FileItem f : c) if (f.sharp > keeper.sharp) keeper = f;
        return keeper;
    }

    static String burstWhy(FileItem f, FileItem keeper) {
        String name = keeper == null ? "another shot" : keeper.name();
        if (keeper == null || keeper.quality == null || f.quality == null) return "Near-duplicate of sharper " + (keeper == null ? "shot" : keeper.rel);
        List<String> why = PhotoQuality.reasons(keeper.quality, f.quality);
        if (why.isEmpty()) return "Near-duplicate of " + name + ", practically the same shot";
        StringBuilder b = new StringBuilder("Near-duplicate of a better shot, " + name + ": ");
        for (int i = 0; i < why.size(); i++) b.append(i == 0 ? "" : ", ").append(why.get(i).toLowerCase(java.util.Locale.ROOT));
        return b.toString();
    }

    private static int find(int[] p, int x) {
        while (p[x] != x) { p[x] = p[p[x]]; x = p[x]; }
        return x;
    }
}
