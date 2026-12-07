package com.storageplanner.test;

import com.storageplanner.core.*;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.*;
import com.storageplanner.core.Scanner;

/**
 * Pre-training experiment (not a test, not in CI): a fake dataset of files, their tags, a "true" action for each
 * (keep / compress / delete, given by a hand-written typical-user policy plus some noise), and the action the
 * built-in rules suggest. A tag-only classifier (multinomial logistic regression: tags in, three actions with a
 * confidence out) is trained on 80% and compared with the rules on the other 20%.
 *
 * The files are invented FileItems pushed through the app's real code (UnitBuilder, FinalPlan, Tags, Learner.features),
 * so the tags are exactly what the app would compute and the rules' action is what the app would suggest.
 *
 * usage: PretrainLab [files=4000] [dataset.tsv] [seed=7]
 */
public final class PretrainLab {
    static final long NOW = 1795000000000L, DAY = 86400000L, MB = 1000000L;
    static final String K = FinalPlan.KEEP, C = FinalPlan.COMPRESS, D = FinalPlan.DELETE;
    static final String[] ACTIONS = {K, C, D};

    static Random rnd;
    static int n;
    static final Map<FileItem, String> kindOf = new LinkedHashMap<FileItem, String>();   // archetype
    static final Map<FileItem, String> truth = new LinkedHashMap<FileItem, String>();    // the "true" action

    // ------------------------------------------------------------------ fake files

    static double r(double a, double b) { return a + rnd.nextDouble() * (b - a); }
    static boolean p(double x) { return rnd.nextDouble() < x; }
    static int age(int max) { return 1 + (int) Math.round(Math.pow(rnd.nextDouble(), 1.6) * max); }   // more recent files than old

    static FileItem file(String rel, String area, String type, long size, int ageDays) {
        n++;
        FileItem f = new FileItem(rel.replace("#", String.valueOf(n)), "/sd/" + n, size, NOW - ageDays * DAY - rnd.nextInt(80000000));
        f.area = area; f.type = type;
        return f;
    }

    static ImageSignals.S signals(double luma, double dark, double colour, double paper, double flat) {
        ImageSignals.S s = new ImageSignals.S();
        s.meanLuma = luma; s.darkFrac = dark; s.colorful = colour; s.paper = paper; s.flat = flat; s.contrast = 40; s.glare = 0;
        return s;
    }

    static void mirage(FileItem f, String style, int people, String objects, String scene, boolean sees, boolean reference) {
        f.mirageVersion = AlgorithmV3.VERSION; f.mirageStyle = style; f.miragePeople = people; f.mirageObjects = objects;
        f.mirageScene = scene; f.mirageSees = sees; f.mirageReference = reference; f.v3Category = f.category;
    }

    static FileItem picture(String rel, String area, String type, long size, int ageDays, int w, int h, String category) {
        FileItem f = file(rel, area, type, size, ageDays);
        f.width = w; f.height = h; f.category = category; f.sortVersion = 6;
        f.taken = area.equals("camera") ? f.mtime : 0; f.favourite = Boolean.FALSE;
        return f;
    }

    static final String[] OBJECTS = {"car", "tree", "building", "dog", "cake", "food", "flower", "beach", "mountain", "cat", "table", "laptop"};
    static String objects(int k) { Set<String> s = new LinkedHashSet<String>(); for (int i = 0; i < k; i++) s.add(OBJECTS[rnd.nextInt(OBJECTS.length)]); return String.join(", ", s); }

    /** One file of the given archetype, with its "true" action (what a typical user would do). */
    static FileItem make(String kind) {
        FileItem f; String act;
        switch (kind) {
            case "camera_people": {
                int a = age(1500); long size = (long) (r(2, 7) * MB);
                f = picture("DCIM/Camera/IMG_#.jpg", "camera", "jpeg", size, a, 4000, 3000, PhotoCategory.PEOPLE);
                f.faces = 1 + rnd.nextInt(4); f.eyeFaces = f.faces; f.eyesOpen = p(0.85) ? f.faces : 0; f.smiling = rnd.nextInt(f.faces + 1); f.looking = f.faces;
                f.sharp = p(0.12) ? r(0.3, 2) : r(8, 90); f.signals = signals(r(80, 170), r(0, 0.1), r(20, 70), r(0, 0.1), r(0, 0.05));
                f.aesthetic = (float) r(3, 8); f.favourite = p(0.08);
                mirage(f, AlgorithmV3.PHOTOGRAPH, f.faces, objects(1), "setting indoor", true, false);
                // people photos are kept; big old ones are fine to compress
                act = a > 365 && size > 4 * MB ? C : K;
                break;
            }
            case "camera_scenery": {
                int a = age(1500); long size = (long) (r(2, 6) * MB);
                f = picture("DCIM/Camera/IMG_#.jpg", "camera", "jpeg", size, a, 4000, 3000, PhotoCategory.PHOTO);
                f.faces = 0; f.sharp = p(0.15) ? r(0.3, 2) : r(8, 90); f.signals = signals(r(60, 190), r(0, 0.2), r(20, 90), r(0, 0.1), r(0, 0.05));
                f.aesthetic = (float) r(2, 8);
                f.scene = new float[] {p(0.3) ? 0.6f : 0.05f, p(0.4) ? 0.7f : 0.05f, p(0.15) ? 0.7f : 0.02f, p(0.1) ? 0.6f : 0.02f, (float) r(0, 0.5)};
                f.sceneVersion = 1;
                mirage(f, AlgorithmV3.PHOTOGRAPH, 0, objects(2), "setting outdoor", true, false);
                // nice ones kept, dull old ones compressed, blurry ugly ones deleted
                act = f.sharp < 2 && f.aesthetic < 4 ? D : f.aesthetic >= 5.5 ? K : a > 180 ? C : K;
                break;
            }
            case "accidental": {
                f = picture("DCIM/Camera/IMG_#.jpg", "camera", "jpeg", (long) (r(0.6, 3) * MB), age(900), 4000, 3000, PhotoCategory.ACCIDENTAL);
                f.faces = 0; f.sharp = r(0.1, 1.5); f.signals = signals(r(5, 40), r(0.6, 0.95), r(0, 10), 0, r(0, 0.2)); f.aesthetic = (float) r(1, 3);
                mirage(f, AlgorithmV3.UNSPECIFIED, 0, "", "", false, false);
                act = D;
                break;
            }
            case "reference_photo": {
                int a = age(700);
                f = picture("DCIM/Camera/IMG_#.jpg", "camera", "jpeg", (long) (r(2, 5) * MB), a, 4000, 3000, PhotoCategory.PHOTO);
                f.faces = 0; f.sharp = r(5, 60); f.signals = signals(r(90, 180), r(0, 0.1), r(10, 40), r(0.1, 0.4), r(0, 0.1)); f.aesthetic = (float) r(2, 5);
                mirage(f, AlgorithmV3.PHOTOGRAPH, 0, p(0.5) ? "price tag, shelf" : "sign, board", "setting shop", true, true);
                act = a > 60 ? D : K;
                break;
            }
            case "screenshot": {
                int a = age(800);
                String[] cats = {PhotoCategory.SCREENSHOT, PhotoCategory.CHAT, PhotoCategory.PAYMENT, PhotoCategory.OTP, PhotoCategory.SCREENSHOT};
                String cat = cats[rnd.nextInt(cats.length)];
                f = picture("Pictures/Screenshots/Screenshot_#.png", "screenshot", "png", (long) (r(0.1, 1.5) * MB), a, 1080, 2400, cat);
                f.faces = 0; f.signals = signals(r(120, 230), r(0, 0.2), r(5, 40), r(0.2, 0.7), r(0.4, 0.8)); f.text = "some words on a screen";
                mirage(f, AlgorithmV3.SCREENSHOT, 0, "", "", true, false);
                // one-time codes go, payments are kept a year, chats a month, the rest three months
                act = cat.equals(PhotoCategory.OTP) ? D : cat.equals(PhotoCategory.PAYMENT) ? (a > 365 ? D : K)
                        : cat.equals(PhotoCategory.CHAT) ? (a > 30 ? D : K) : (a > 90 ? D : K);
                break;
            }
            case "chat_meme": {
                int a = age(600); boolean greeting = p(0.4);
                f = picture("WhatsApp/Media/WhatsApp Images/IMG-#-WA0001.jpg", "wa_image", "jpeg", (long) (r(0.05, 0.4) * MB), a, 1080, 1080,
                        greeting ? PhotoCategory.GREETING : PhotoCategory.GRAPHIC);
                f.faces = 0; f.signals = signals(r(80, 200), r(0, 0.2), r(30, 90), r(0, 0.2), r(0.1, 0.5));
                mirage(f, p(0.7) ? AlgorithmV3.DRAWN : AlgorithmV3.COLLAGE, 0, p(0.5) ? "flower" : "", "", p(0.5), false);
                act = a > 14 ? D : K;
                break;
            }
            case "chat_people": {
                int a = age(900);
                f = picture("WhatsApp/Media/WhatsApp Images/IMG-#-WA0002.jpg", "wa_image", "jpeg", (long) (r(0.1, 0.5) * MB), a, 1600, 1200, PhotoCategory.PEOPLE);
                f.faces = 1 + rnd.nextInt(5); f.signals = signals(r(80, 170), r(0, 0.1), r(20, 70), 0, r(0, 0.05)); f.sharp = r(5, 50);
                mirage(f, AlgorithmV3.PHOTOGRAPH, f.faces, objects(1), "setting indoor", true, false);
                act = K;
                break;
            }
            case "chat_forward_video": {
                int a = age(600);
                f = file("WhatsApp/Media/WhatsApp Video/VID-#-WA0003.mp4", "wa_video", "mp4", (long) (r(1, 15) * MB), a);
                f.width = 480; f.height = 854; f.vcodec = "video/avc"; f.bitrate = 900000; f.durationMs = (long) r(8000, 90000); f.fps = 30;
                f.videoVersion = VideoCheck.VERSION; f.vFrames = 5; f.vDark = 0; f.vPeople = p(0.3) ? 1 : 0; f.vWords = p(0.6) ? 8 : 0;
                f.vMotion = r(2, 20); f.vSharpMax = r(5, 40); f.vAudio = 1; f.vQuiet = r(0, 0.5);
                act = a > 30 ? D : K;
                break;
            }
            case "camera_video": {
                int a = age(1500); boolean accidental = p(0.15);
                long dur = accidental ? (long) r(500, 3000) : (long) r(10000, 400000);
                f = file("DCIM/Camera/VID_#.mp4", "camera", "mp4", Math.max(MB, dur * 17000000L / 8000L), a);
                f.width = 1920; f.height = 1080; f.vcodec = "video/avc"; f.bitrate = 17000000; f.durationMs = dur; f.fps = 30;
                f.videoVersion = VideoCheck.VERSION; f.vFrames = 5; f.vDark = accidental ? 4 : 0; f.vPeople = accidental ? 0 : rnd.nextInt(3);
                f.vWords = 0; f.vMotion = accidental ? 1 : r(5, 30); f.vSharpMax = accidental ? 0.5 : r(20, 70); f.vAudio = 1; f.vQuiet = accidental ? 0.95 : r(0, 0.6);
                act = accidental ? D : f.size > 200 * MB ? C : K;
                break;
            }
            case "receipt": {
                int a = age(800);
                f = picture("DCIM/Camera/IMG_#.jpg", "camera", "jpeg", (long) (r(1.5, 4) * MB), a, 3000, 4000, p(0.5) ? PhotoCategory.RECEIPT : PhotoCategory.BILL);
                f.faces = 0; f.signals = signals(r(150, 220), r(0, 0.05), r(0, 15), r(0.5, 0.8), r(0, 0.1)); f.sharp = r(5, 40); f.text = "total amount tax";
                mirage(f, AlgorithmV3.PHOTOGRAPH, 0, "receipt", "", true, true);
                act = a > 180 ? D : K;
                break;
            }
            case "ticket": {
                int a = age(400);
                f = picture("Download/ticket_#.png", "download", "png", (long) (r(0.1, 0.6) * MB), a, 1080, 1920, PhotoCategory.TICKET);
                f.faces = 0; f.catDate = f.mtime + (long) (r(1, 20) * DAY); f.signals = signals(r(150, 220), 0, r(10, 40), r(0.4, 0.7), r(0.3, 0.7));
                act = f.catDate < NOW - 7 * DAY ? D : K;
                break;
            }
            case "document_pdf": {
                f = file("Download/statement_#.pdf", p(0.5) ? "download" : "wa_doc", "pdf", (long) (r(0.1, 8) * MB), age(1500));
                f.pdfVersion = PdfCheck.VERSION; f.pdfPages = 1 + rnd.nextInt(20); f.pdfScan = p(0.3) ? 1 : 0;
                act = K;
                break;
            }
            case "installer": {
                f = file("Download/app_#.apk", "download", "zip", (long) (r(10, 120) * MB), age(400));
                f.apkPackage = "com.app." + rnd.nextInt(4); f.apkVersion = 10;
                act = D;
                break;
            }
            case "music": {
                f = file("Music/song_#.mp3", "music", "mp3", (long) (r(3, 12) * MB), age(2000));
                f.bitrate = p(0.5) ? 320000 : 128000;
                act = K;
                break;
            }
            default: throw new IllegalArgumentException(kind);
        }
        kindOf.put(f, kind); truth.put(f, act);
        return f;
    }

    static final String[] KINDS = {"camera_people", "camera_scenery", "accidental", "reference_photo", "screenshot", "chat_meme", "chat_people",
        "chat_forward_video", "camera_video", "receipt", "ticket", "document_pdf", "installer", "music"};
    static final double[] SHARE = {18, 14, 4, 4, 14, 16, 8, 6, 5, 3, 2, 3, 1, 2};

    static String pick() {
        double t = 0; for (double s : SHARE) t += s;
        double x = rnd.nextDouble() * t;
        for (int i = 0; i < KINDS.length; i++) { x -= SHARE[i]; if (x <= 0) return KINDS[i]; }
        return KINDS[0];
    }

    /** An exact copy of a picture somewhere else: the copy should go. */
    static FileItem copyOf(FileItem o) {
        n++;
        FileItem f = new FileItem(o.rel.replace(".", "_copy" + n + "."), "/sd/" + n, o.size, o.mtime + DAY);
        f.area = o.area; f.type = o.type; f.width = o.width; f.height = o.height; f.category = o.category; f.sortVersion = o.sortVersion;
        f.faces = o.faces; f.signals = o.signals; f.sharp = o.sharp; f.aesthetic = o.aesthetic; f.taken = o.taken; f.favourite = o.favourite;
        if (o.mirageVersion != 0) mirage(f, o.mirageStyle, o.miragePeople, o.mirageObjects, o.mirageScene, o.mirageSees, o.mirageReference);
        o.sha256 = f.sha256 = "sha" + n;
        kindOf.put(f, kindOf.get(o) + "+copy"); truth.put(f, D);
        return f;
    }

    // ------------------------------------------------------------------ the model: tags in, keep / compress / delete out

    static final class Model {
        final Map<String, double[]> w = new HashMap<String, double[]>();
        double[] bias = new double[3];

        double[] probs(String[] x) {
            double[] z = bias.clone();
            for (String t : x) { double[] v = w.get(t); if (v != null) for (int k = 0; k < 3; k++) z[k] += v[k]; }
            double m = Math.max(z[0], Math.max(z[1], z[2])), s = 0;
            for (int k = 0; k < 3; k++) { z[k] = Math.exp(z[k] - m); s += z[k]; }
            for (int k = 0; k < 3; k++) z[k] /= s;
            return z;
        }

        void train(List<String[]> xs, List<Integer> ys, int epochs, double rate, double l2, long seed) {
            Integer[] order = new Integer[xs.size()];
            for (int i = 0; i < order.length; i++) order[i] = i;
            Random sh = new Random(seed);
            for (int e = 0; e < epochs; e++) {
                Collections.shuffle(Arrays.asList(order), sh);
                double lr = rate / (1 + 0.1 * e);
                for (int i : order) {
                    String[] x = xs.get(i); int y = ys.get(i);
                    double[] pr = probs(x);
                    for (int k = 0; k < 3; k++) {
                        double g = pr[k] - (k == y ? 1 : 0);
                        bias[k] -= lr * g;
                        for (String t : x) {
                            double[] v = w.get(t);
                            if (v == null) { v = new double[3]; w.put(t, v); }
                            v[k] -= lr * (g + l2 * v[k]);
                        }
                    }
                }
            }
        }
    }

    static int idx(String a) { return a.equals(K) ? 0 : a.equals(C) ? 1 : 2; }
    static int argmax(double[] p) { int b = 0; for (int k = 1; k < 3; k++) if (p[k] > p[b]) b = k; return b; }
    static String pct(int a, int b) { return b == 0 ? "-" : String.format(Locale.ROOT, "%.1f%%", 100.0 * a / b); }

    public static void main(String[] args) throws Exception {
        int total = args.length > 0 ? Integer.parseInt(args[0]) : 4000;
        long seed = args.length > 2 ? Long.parseLong(args[2]) : 7;
        rnd = new Random(seed);

        Scanner.Result r = new Scanner.Result();
        r.now = NOW; r.total = 128L << 30; r.free = 10L << 30;
        for (int i = 0; i < 4; i++) {                                              // the installers' apps are installed
            AppItem app = new AppItem("com.app." + i, "App " + i);
            app.versionCode = 12; app.lastUsed = NOW - 3 * DAY; app.firstInstall = NOW - 400 * DAY; app.hasLauncher = true;
            r.apps.add(app);
        }
        List<FileItem> originals = new ArrayList<FileItem>();
        while (r.files.size() < total) {
            FileItem f = make(pick());
            r.files.add(f);
            if (f.category != null && p(0.04)) originals.add(f);
        }
        for (FileItem o : originals) r.files.add(copyOf(o));

        // what the app would compute: rules' suggestion and the tags
        UnitBuilder ub = new UnitBuilder(r, new Estimates(), 34, RuleSet.defaults());
        Map<String, Unit> units = new HashMap<String, Unit>();
        for (Unit u : ub.units) units.put(u.id, u);
        Tags.Context ctx = Tags.context(r, ub.det);
        List<FinalPlan.Entry> plan = FinalPlan.build(r.files, units, new HashMap<String, String>(), new HashSet<String>(), new HashMap<String, String>());
        Map<FileItem, String> rules = new HashMap<FileItem, String>();
        Map<FileItem, String> reason = new HashMap<FileItem, String>();
        for (FinalPlan.Entry e : plan) { rules.put(e.file, e.suggestedAction == null ? K : e.suggestedAction); reason.put(e.file, e.reason()); }

        // the dataset, with 5% noise in the "true" action (people are not consistent)
        List<FileItem> files = new ArrayList<FileItem>(r.files);
        Collections.shuffle(files, rnd);
        List<String[]> xs = new ArrayList<String[]>();
        List<Integer> ys = new ArrayList<Integer>();
        int noisy = 0;
        for (FileItem f : files) {
            String y = truth.get(f);
            if (p(0.05)) { String z = ACTIONS[rnd.nextInt(3)]; if (!z.equals(y)) noisy++; y = z; truth.put(f, y); }
            xs.add(Learner.features(Tags.of(f, ctx, NOW)));
            ys.add(idx(y));
        }
        if (args.length > 1) {
            PrintWriter out = new PrintWriter(new OutputStreamWriter(new FileOutputStream(new File(args[1])), StandardCharsets.UTF_8));
            out.println("# fake files: archetype, true action (hand-written typical-user policy + 5% noise), rules' action, rule reason, tags");
            out.println("archetype\ttrue_action\trules_action\trules_reason\ttags");
            for (int i = 0; i < files.size(); i++) {
                FileItem f = files.get(i);
                out.println(kindOf.get(f) + "\t" + truth.get(f) + "\t" + rules.get(f) + "\t" + (reason.get(f) == null ? "" : reason.get(f)) + "\t" + String.join(" ", xs.get(i)));
            }
            out.close();
        }

        int cut = files.size() * 8 / 10;
        System.out.println("== Dataset");
        System.out.println(files.size() + " files (" + originals.size() + " exact copies), " + noisy + " labels changed by noise; train " + cut + ", test " + (files.size() - cut));
        int[] dist = new int[3]; for (int y : ys) dist[y]++;
        System.out.println("true actions: keep " + dist[0] + ", compress " + dist[1] + ", delete " + dist[2]);
        Set<String> vocab = new HashSet<String>(); for (String[] x : xs) vocab.addAll(Arrays.asList(x));
        double avg = 0; for (String[] x : xs) avg += x.length;
        System.out.println(String.format(Locale.ROOT, "distinct tag values: %d, tags per file: %.1f", vocab.size(), avg / xs.size()));

        Model m = new Model();
        long t0 = System.nanoTime();
        m.train(xs.subList(0, cut), ys.subList(0, cut), 30, 0.2, 0.002, 42);
        System.out.println(String.format(Locale.ROOT, "trained in %.2f s", (System.nanoTime() - t0) / 1e9));

        // ---- results on the test files
        int[][] cm = new int[3][3], cr = new int[3][3];
        int ok = 0, okRules = 0, nTest = files.size() - cut;
        double[] th = {0.5, 0.6, 0.7, 0.8, 0.9, 0.95};
        int[] cov = new int[th.length], covOk = new int[th.length], hyb = new int[th.length], covDisagree = new int[th.length], covDisOk = new int[th.length];
        int[] bucketN = new int[5], bucketOk = new int[5]; double[] bucketP = new double[5];
        Map<String, int[]> perKind = new TreeMap<String, int[]>();
        for (int i = cut; i < files.size(); i++) {
            FileItem f = files.get(i);
            double[] pr = m.probs(xs.get(i));
            int y = ys.get(i), g = argmax(pr), ru = idx(rules.get(f));
            double conf = pr[g];
            cm[y][g]++; cr[y][ru]++;
            if (g == y) ok++;
            if (ru == y) okRules++;
            for (int k = 0; k < th.length; k++) {
                boolean use = conf >= th[k];
                if (use) { cov[k]++; if (g == y) covOk[k]++; if (g != ru) { covDisagree[k]++; if (g == y) covDisOk[k]++; } }
                if ((use ? g : ru) == y) hyb[k]++;
            }
            int b = Math.min(4, (int) ((conf - 1.0 / 3) / (2.0 / 3) * 5));
            bucketN[b]++; bucketP[b] += conf; if (g == y) bucketOk[b]++;
            int[] pk = perKind.get(kindOf.get(f)); if (pk == null) { pk = new int[3]; perKind.put(kindOf.get(f), pk); }
            pk[0]++; if (g == y) pk[1]++; if (ru == y) pk[2]++;
        }
        System.out.println();
        System.out.println("== Test files: agreement with the true action");
        System.out.println("model (tags only): " + pct(ok, nTest) + "    rules: " + pct(okRules, nTest));
        System.out.println();
        System.out.println("confusion, rows = true, columns = predicted (keep compress delete)");
        String[] nm = {"keep    ", "compress", "delete  "};
        for (int y = 0; y < 3; y++) System.out.println(String.format(Locale.ROOT, "  %s  model %5d %5d %5d     rules %5d %5d %5d", nm[y], cm[y][0], cm[y][1], cm[y][2], cr[y][0], cr[y][1], cr[y][2]));
        System.out.println();
        System.out.println("by confidence: use the model only when it is at least this sure, else the rules");
        System.out.println("  threshold  files covered  model right on them  disagrees with rules (model right)  model+rules overall");
        for (int k = 0; k < th.length; k++)
            System.out.println(String.format(Locale.ROOT, "  %.2f       %-14s %-20s %5d (%s)%s %s", th[k], pct(cov[k], nTest), pct(covOk[k], cov[k]),
                    covDisagree[k], pct(covDisOk[k], covDisagree[k]), "                 ".substring(0, Math.max(0, 14 - pct(covDisOk[k], covDisagree[k]).length())), pct(hyb[k], nTest)));
        System.out.println();
        System.out.println("calibration: when the model says it is X sure, how often it is right");
        for (int b = 0; b < 5; b++) if (bucketN[b] > 0)
            System.out.println(String.format(Locale.ROOT, "  says %.2f-%.2f: %5d files, mean %.2f, right %s", 1.0 / 3 + b * 2.0 / 15, 1.0 / 3 + (b + 1) * 2.0 / 15,
                    bucketN[b], bucketP[b] / bucketN[b], pct(bucketOk[b], bucketN[b])));
        System.out.println();
        System.out.println("by kind of file (test files): model right / rules right");
        for (Map.Entry<String, int[]> e : perKind.entrySet())
            System.out.println(String.format(Locale.ROOT, "  %-26s %4d  model %-7s rules %s", e.getKey(), e.getValue()[0], pct(e.getValue()[1], e.getValue()[0]), pct(e.getValue()[2], e.getValue()[0])));

        // ---- what it learned
        System.out.println();
        System.out.println("== Strongest tags for each action (weight for that action minus the mean of the other two)");
        for (int k = 0; k < 3; k++) {
            final int kk = k;
            List<Map.Entry<String, double[]>> l = new ArrayList<Map.Entry<String, double[]>>(m.w.entrySet());
            Collections.sort(l, new Comparator<Map.Entry<String, double[]>>() {
                public int compare(Map.Entry<String, double[]> a, Map.Entry<String, double[]> b) { return Double.compare(score(b.getValue(), kk), score(a.getValue(), kk)); }
            });
            StringBuilder sb = new StringBuilder("  " + ACTIONS[k] + ": ");
            for (int i = 0; i < 8 && i < l.size(); i++) sb.append(i == 0 ? "" : ", ").append(l.get(i).getKey()).append(String.format(Locale.ROOT, " (%.1f)", score(l.get(i).getValue(), kk)));
            System.out.println(sb);
        }

        // ---- how many labelled files it needs (for the real "Teach" dataset)
        System.out.println();
        System.out.println("== Learning curve: test agreement by number of training files");
        for (int size : new int[] {50, 100, 200, 500, 1000, 2000, cut}) {
            if (size > cut) continue;
            Model s = new Model();
            s.train(xs.subList(0, size), ys.subList(0, size), 30, 0.2, 0.002, 42);
            int c = 0; for (int i = cut; i < files.size(); i++) if (argmax(s.probs(xs.get(i))) == ys.get(i)) c++;
            System.out.println("  " + size + " files: " + pct(c, nTest));
        }
    }

    static double score(double[] v, int k) { double o = 0; for (int j = 0; j < 3; j++) if (j != k) o += v[j]; return v[k] - o / 2; }
}
