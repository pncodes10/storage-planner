package com.storageplanner.test;

import com.storageplanner.core.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Test-only copy of UnitBuilder as of commit ab2d1ec (before the rule engine): the reference RulesEquivalenceTest compares against. Do not change. */
public final class LegacyUnitBuilder {

    // thresholds fixed in the research prototype (not tuned per device)
    public static final double ARCHIVE_IDLE_DAYS = 60, UNINSTALL_IDLE_DAYS = 120;
    public static final double BLUR_REL = 0.25;
    public static final int NEAR_DUP_BITS = 10, SENT_MATCH_BITS = 8;
    public static final long BURST_WINDOW_MS = 10 * 60 * 1000L;
    static final long DAY = 86400000L;
    public static final double OLD_DOWNLOAD_DAYS = 180; public static final long OLD_DOWNLOAD_MIN = 1000000;

    public static final class Detections {
        public final Map<String, String> duplicateOf = new LinkedHashMap<String, String>();
        public final Map<String, String> burstExtraOf = new LinkedHashMap<String, String>();
        public final List<String> blurry = new ArrayList<String>();
        public final Map<String, String> sentCopyOf = new LinkedHashMap<String, String>();
        public int duplicateGroups, burstGroups;
    }

    /** Folders whose files go for being there, or belong to an app: no copy there counts as the one that stays. */
    static final List<String> GOING = Arrays.asList("trash", "thumbnails", "temp", "wa_status", "ext_cache", "ext_data", "residue", "app_obb", "wa_old_backup",
            "telegram_media", "pc_junk", "lost_dir", "logs", "ota", "hidden_cache", "transfer_backup");

    /** The installer of a missing app that stays: the highest version, then the newest; never an exact extra or one in GOING. */
    private FileItem stays(List<FileItem> files, String pkg) {
        FileItem best = null;
        for (FileItem f : files) {
            if (!pkg.equals(f.apkPackage) || f.size == 0 || GOING.contains(f.area) || det.duplicateOf.containsKey(f.rel)) continue;
            if (best == null || f.apkVersion > best.apkVersion || f.apkVersion == best.apkVersion
                    && (f.mtime > best.mtime || f.mtime == best.mtime && f.rel.compareTo(best.rel) < 0)) best = f;
        }
        return best;
    }

    public final List<Unit> units = new ArrayList<Unit>();
    public final Detections det = new Detections();

    public LegacyUnitBuilder(Scanner.Result r, Estimates est, int sdk) {
        long now = r.now;
        Map<String, FileItem> byRel = new HashMap<String, FileItem>();
        for (FileItem f : r.files) byRel.put(f.rel, f);
        Map<String, AppItem> apps = new HashMap<String, AppItem>();
        for (AppItem a : r.apps) apps.put(a.pkg, a);

        // ---------------- apps
        for (AppItem a : r.apps) {
            if (a.cacheBytes >= 1000000) {                                                      // 4.6: nothing under 1 MB
                Unit cu = Unit.forCache(a);
                cu.add(new Option("clear_cache", Techniques.CACHE, a.cacheBytes, Option.R0, true,
                        "Cache of " + a.label + " (rebuilt automatically)"));
                units.add(cu);
            }
            if (a.isSystem || !a.hasLauncher || a.isEssential) continue;
            double idle = a.idleDays(now);
            Unit u = Unit.forApp(a);
            if (sdk >= 35 && idle >= ARCHIVE_IDLE_DAYS)
                u.add(new Option("archive_app", Techniques.ARCHIVE, a.codeBytes, Option.R1, true,
                        a.label + " unused " + Math.round(idle) + " days; archiving keeps its data, reinstalls on tap"));
            if (idle >= UNINSTALL_IDLE_DAYS && (a.isGame || sdk < 35))
                u.add(new Option("uninstall_app", a.isGame ? Techniques.UNINSTALL_GAMES : Techniques.UNINSTALL_APPS,
                        a.codeBytes + a.dataBytes, Option.R4, true,
                        a.label + " unused " + Math.round(idle) + " days; removes the app and its data"));
            if (!u.options.isEmpty()) units.add(u);
        }

        // ---------------- exact duplicates (keep the copy in the most canonical place)
        final List<String> prio = Arrays.asList("camera", "screenshot", "document", "music", "movies", "pictures",
                "download", "wa_doc", "wa_image", "wa_video", "telegram", "wa_sent", "wa_sent_video");
        Map<String, List<FileItem>> bySha = new HashMap<String, List<FileItem>>();
        for (FileItem f : r.files) if (f.sha256 != null) {
            List<FileItem> l = bySha.get(f.sha256);
            if (l == null) { l = new ArrayList<FileItem>(); bySha.put(f.sha256, l); }
            l.add(f);
        }
        for (List<FileItem> g : bySha.values()) {
            if (g.size() < 2) continue;
            Collections.sort(g, new Comparator<FileItem>() {
                public int compare(FileItem a, FileItem b) {
                    int pa = prio.indexOf(a.area), pb = prio.indexOf(b.area);
                    if (pa < 0) pa = GOING.contains(a.area) ? 100 : 99; if (pb < 0) pb = GOING.contains(b.area) ? 100 : 99;   // 4.6
                    if (pa != pb) return pa - pb;
                    if (a.rel.length() != b.rel.length()) return a.rel.length() - b.rel.length();
                    return a.rel.compareTo(b.rel);
                }
            });
            det.duplicateGroups++;
            for (int i = 1; i < g.size(); i++) det.duplicateOf.put(g.get(i).rel, g.get(0).rel);
        }

        // ---------------- bursts (near-duplicates taken within minutes) and blur, camera photos only
        List<FileItem> cam = cameraPhotos(r.files);
        for (List<FileItem> c : burstClusters(r.files)) {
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
                if (f.sharp < BLUR_REL * med && !det.burstExtraOf.containsKey(f.rel)) det.blurry.add(f.rel);
        }

        // ---------------- WhatsApp "Sent" copies of photos still in the camera roll
        for (FileItem s : r.files) {
            if (!s.area.equals("wa_sent") || !s.hasPhash || s.height == 0) continue;
            double ar = (double) s.width / s.height;
            for (FileItem c : cam) {
                if (c.height == 0 || det.burstExtraOf.containsKey(c.rel) || det.blurry.contains(c.rel)) continue;
                if (Math.abs((double) c.width / c.height - ar) < 0.02 && ImageFeatures.hamming(c.phash, s.phash) <= SENT_MATCH_BITS) {
                    det.sentCopyOf.put(s.rel, c.rel); break;
                }
            }
        }
        VideoCheck.sentCopies(r.files, det.sentCopyOf);              // 1.12: and of camera videos
        int ncs = 0;                                                 // 1.12: sharpness of camera photos, for blurred videos
        for (FileItem f : r.files) if ("camera".equals(f.area) && f.sharp >= 0) ncs++;
        double[] camSharp = new double[ncs]; ncs = 0;
        for (FileItem f : r.files) if ("camera".equals(f.area) && f.sharp >= 0) camSharp[ncs++] = f.sharp;
        Arrays.sort(camSharp);

        // ---------------- per-file units
        java.util.Set<String> keepers = new java.util.HashSet<String>();
        keepers.addAll(det.duplicateOf.values()); keepers.addAll(det.burstExtraOf.values()); keepers.addAll(det.sentCopyOf.values());
        java.util.Set<String> kept = new java.util.HashSet<String>();
        for (FileItem f : r.files) if (f.apkPackage != null && !apps.containsKey(f.apkPackage) && stays(r.files, f.apkPackage) == f) kept.add(f.rel);
        keepers.addAll(kept);
        for (FileItem f : r.files) {
            Unit u = Unit.forFile(f);
            String a = f.area; long s = f.size; double age = f.ageDays(now);
            if (a.equals("thumbnails")) u.add(new Option("delete", Techniques.JUNK, s, Option.R0, true, "Thumbnail cache, regenerated by the gallery"));
            else if (a.equals("temp") && age > 1) u.add(new Option("delete", Techniques.JUNK, s, Option.R0, true, "Stale temporary or partial download"));
            else if (a.equals("residue")) u.add(new Option("delete", Techniques.JUNK, s, Option.R0, true, "Left behind by uninstalled " + f.pkg));
            else if (a.equals("pc_junk")) u.add(new Option("delete", Techniques.JUNK, s, Option.R0, true, "Left by a computer when files were copied (.DS_Store, Thumbs.db, ...)"));
            else if (a.equals("logs")) u.add(new Option("delete", Techniques.JUNK, s, Option.R0, true, "Log or crash report an app wrote"));
            else if (a.equals("hidden_cache")) u.add(new Option("delete", Techniques.JUNK, s, Option.R1, true, "Cache or work file an app left in a hidden folder"));
            else if (a.equals("ota")) u.add(new Option("delete", Techniques.JUNK, s, Option.R1, true, "Downloaded system update; the phone fetches it again if it still needs it"));
            else if (a.equals("lost_dir")) u.add(new Option("delete", Techniques.JUNK, s, Option.R4, true, "Piece of a file recovered after a storage error; open it first if you lost something"));
            else if (a.equals("transfer_backup")) u.add(new Option("delete", Techniques.JUNK, s, Option.R4, true, "Copy made by a phone-transfer or backup tool; check you no longer need it"));
            else if (a.equals("ext_cache")) u.add(new Option("delete", Techniques.CACHE, s, Option.R0, true, "Cache of " + f.pkg));
            else if (a.equals("wa_status") && age > 1) u.add(new Option("delete", Techniques.JUNK, s, Option.R0, true, "Expired WhatsApp status"));
            else if (a.equals("trash")) u.add(new Option("delete", Techniques.TRASH, s, Option.R1, true, "Already in trash; purge now instead of after 30 days"));
            else if (a.equals("telegram_media")) u.add(new Option("delete", Techniques.TELEGRAM, s, Option.R1, true, "Re-downloadable from Telegram's cloud (Telegram > Settings > Data and storage > Storage usage)"));
            else if (a.equals("wa_old_backup")) u.add(new Option("delete", Techniques.WA_BACKUP, s, Option.R1, true, "Older local chat backup; WhatsApp keeps the newest"));

            boolean dot = f.rel.startsWith(".") || f.rel.contains("/.");                                             // 4.6: empty and broken files
            if (s == 0 && age > 1 && !dot && !a.equals("app_media") && !a.equals("app_obb") && !a.equals("ext_data") && !a.equals("ext_cache") && !a.equals("wa_other"))
                u.add(new Option("delete", Techniques.EMPTY, s, Option.R1, true, "There is nothing in this file (0 bytes)"));
            if (f.opens == 0 && age > 1 && !dot && Tags.IMAGE.equals(Tags.kind(f)))
                u.add(new Option("delete", Techniques.EMPTY, s, Option.R1, true, "Broken: the phone reads the whole file and can show nothing of it"));
            String dupOf = det.duplicateOf.get(f.rel);
            AppItem inst = f.apkPackage == null ? null : apps.get(f.apkPackage);                                    // 4.6: any version, and before the copies
            if (inst != null) u.add(new Option("delete", Techniques.INSTALLED_APK, s, Option.R1, true, "Installer for " + inst.label + ", already installed"));
            if (dupOf != null) u.add(new Option("delete", Techniques.DUPLICATES, s, Option.R1, true, "Identical to " + dupOf));
            FileItem stays = f.apkPackage == null || inst != null ? null : stays(r.files, f.apkPackage);              // 4.6: one installer of a missing app stays
            if (stays != null && stays != f && s > 0 && dupOf == null && !GOING.contains(f.area))
                u.add(new Option("delete", Techniques.INSTALLER_EXTRAS, s, Option.R4, true, "The app is not installed, and another installer of it stays: " + stays.rel));
            String sentOf = det.sentCopyOf.get(f.rel);
            if (sentOf != null) u.add(new Option("delete", Techniques.SENT, s, Option.R1, true, "Compressed copy of " + sentOf + ", which is kept"));
            String burstOf = det.burstExtraOf.get(f.rel);
            if (burstOf != null) u.add(new Option("delete", Techniques.BURSTS, s, Option.R4, true, burstWhy(f, byRel.get(burstOf))));
            if (PhotoCategory.ACCIDENTAL.equals(f.category) && f.mirageVersion > 0 && !f.mirageSees)       // 1.13: only once Mirage looked and sees nothing; 4.6: before the blurry reason
                u.add(new Option("delete", Techniques.ACCIDENTAL, s, Option.R4, true, "Almost nothing visible in this shot"));
            if (det.blurry.contains(f.rel)) u.add(new Option("delete", Techniques.BLURRY, s, Option.R4, true, "Much softer than your other photos"));
            // picture categories (1.6)
            if (f.category != null) {
                String c = f.category;
                if (c.equals(PhotoCategory.OTP) && age > 1)
                    u.add(new Option("delete", Techniques.OTP_SHOTS, s, Option.R4, true, "Screenshot of a one-time code, " + Math.round(age) + " days old"));
                else if (c.equals(PhotoCategory.PAYMENT) && age > 90)
                    u.add(new Option("delete", Techniques.OLD_PAYMENTS, s, Option.R4, true, "Payment confirmation from " + Math.round(age) + " days ago"));
                else if (c.equals(PhotoCategory.TICKET) && (f.catDate > 0 ? now - f.catDate > 7 * DAY : age > 180))
                    u.add(new Option("delete", Techniques.EXPIRED_TICKETS, s, Option.R4, true,
                            f.catDate > 0 ? "Ticket for " + Report.day(f.catDate) + ", which has passed" : "Ticket saved " + Math.round(age) + " days ago"));
                else if (c.equals(PhotoCategory.GREETING) && age > 7 && (a.startsWith("wa_") || a.equals("telegram_media")))
                    u.add(new Option("delete", Techniques.GREETINGS, s, Option.R4, true, "Greeting image received " + Math.round(age) + " days ago"));
                else if (c.equals(PhotoCategory.GRAPHIC) && age > 7 && (a.equals("wa_image") || a.equals("telegram_media") || a.equals("download") || a.equals("pictures")))
                    u.add(new Option("delete", Techniques.FORWARDS, s, Option.R4, true, "Meme or forwarded image, " + Math.round(age) + " days old"));   // 1.11
            }
            boolean image = Tags.IMAGE.equals(Tags.kind(f));
            if (image && f.mirageVersion > 0 && f.mirageReference && age > 60                                  // 1.11: Mirage reference photos
                    && (PhotoCategory.PHOTO.equals(f.category) || PhotoCategory.QR.equals(f.category)))        // 4.6: plain photos and codes only
                u.add(new Option("delete", Techniques.REFERENCE, s, Option.R4, true,
                        "Photo of something to remember (a sign, label, screen...), " + Math.round(age) + " days old"));
            boolean video = Tags.VIDEO.equals(Tags.kind(f));                                                     // 1.12: videos
            if (video && a.equals("camera") && Boolean.TRUE.equals(VideoCheck.accidental(f, camSharp)))       // 1.15: by the junk score
                u.add(new Option("delete", Techniques.ACCIDENTAL_CLIPS, s, Option.R4, true, "Junk score " + VideoCheck.junkScore(f, camSharp)
                        + " of 100: very short, dark or covered, blurred, still or silent, and nobody in it"));
            if (a.equals("download") && age > OLD_DOWNLOAD_DAYS && s >= OLD_DOWNLOAD_MIN && u.options.isEmpty() && !kept.contains(f.rel))
                u.add(new Option("delete", Techniques.OLD_DOWNLOADS, s, Option.R4, true, "Download not changed for " + Math.round(age) + " days"));

            // re-encoding (estimated or calibrated sizes)
            if (f.type != null) {
                if (f.type.equals("jpeg") && (a.equals("camera") || a.equals("pictures")) && Estimates.bpp(f) >= 1.0)
                    u.add(new Option("reencode_photo", Techniques.PHOTOS, (long) (s * est.cameraPhoto), Option.R2, false,
                            "Visually identical at matched quality; " + est.photoSource));
                else if (f.type.equals("jpeg") && (a.equals("wa_image") || a.equals("wa_sent")) && Estimates.bpp(f) >= 0.5)
                    u.add(new Option("reencode_photo", Techniques.CHAT_IMAGES, (long) (s * est.chatImage), Option.R2, false,
                            "Visually identical at matched quality; " + est.chatSource));
                else if (f.type.equals("png") && a.equals("screenshot"))
                    u.add(new Option("lossless_image", Techniques.SCREENSHOTS, (long) (s * est.screenshotLossless), Option.R1, false,
                            "Pixel-identical; " + est.screenshotSource));
                else if ((f.type.equals("mp4") || f.type.equals("mkv")) && f.vcodec != null) {
                    double v = est.video(f);
                    if (v > 0) u.add(new Option("reencode_video", Techniques.VIDEOS, (long) (s * v), Option.R2, false,
                            String.format("H.264 at %.1f Mbps; HEVC at matched quality (estimate)", f.bitrate / 1e6)));
                } else if (a.equals("music") && f.bitrate > 0) {
                    double m = est.music(f);
                    if (m > 0) u.add(new Option("reencode_audio", Techniques.MUSIC, (long) (s * m), Option.R3, false,
                            String.format("%d kbps -> 128 kbps; small audible trade-off for some listeners", f.bitrate / 1000)));
                }
            }
            if (PhotoCategory.PEOPLE.equals(f.category) || image && f.mirageVersion > 0 && f.miragePeople >= 1 && !"drawn".equals(f.mirageStyle) && !"collage".equals(f.mirageStyle)) {
                for (java.util.Iterator<Option> it = u.options.iterator(); it.hasNext(); ) {   // 1.11: people seen by Mirage, never deleted; 4.6: nor sorted as People
                    Option o = it.next();
                    if (o.action.equals("delete") && !o.technique.equals(Techniques.DUPLICATES) && !o.technique.equals(Techniques.SENT)
                            && !o.technique.equals(Techniques.BURSTS)) it.remove();
                }
            }
            if (PhotoCategory.ID.equals(f.category)) {             // ID documents: only an identical extra copy may go
                for (java.util.Iterator<Option> it = u.options.iterator(); it.hasNext(); ) {
                    Option o = it.next();
                    if (o.action.equals("delete") && !o.technique.equals(Techniques.DUPLICATES)) it.remove();
                }
            }
            if (!u.options.isEmpty()) units.add(u);
            else if (keepers.contains(f.rel) || f.category != null) units.add(u);   // no options, but the user may pick it for deletion
        }
    }

    /** Camera photos with features, oldest first (the burst search input). */
    static List<FileItem> cameraPhotos(List<FileItem> files) {
        List<FileItem> cam = new ArrayList<FileItem>();
        for (FileItem f : files) if ("camera".equals(f.area) && f.hasPhash && f.sharp >= 0) cam.add(f);
        Collections.sort(cam, new Comparator<FileItem>() {
            public int compare(FileItem a, FileItem b) { return a.mtime < b.mtime ? -1 : a.mtime > b.mtime ? 1 : a.rel.compareTo(b.rel); }
        });
        return cam;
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
