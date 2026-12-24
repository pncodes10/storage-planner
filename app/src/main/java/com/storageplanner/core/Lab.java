package com.storageplanner.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Algorithm Lab: runs each picture algorithm of the app on pictures the user picks, step by step, and writes
 * every number to a log. It calls the same code as a scan (same decode sizes, same thresholds), so what the
 * Lab shows is what the scan decides. Pure Java on top of Platform, so it is also tested on the desktop.
 */
public final class Lab {
    private Lab() {}

    /** Where the Lab writes its lines (the screen and the log file). */
    public interface Out { void line(String s); }

    /** A picked picture. mtime is the time the scan would use (the file's modified time). */
    public static final class Pic {
        public final String path, name;
        public final long size, mtime;
        public String area = "camera";        // how to treat it for sorting: camera, screenshot, wa_image, download
        public String rel, type;              // a picture on the phone itself (Try on my pictures): its real path and file type; null for picked copies
        public Pic(String path, String name, long size, long mtime) { this.path = path; this.name = name; this.size = size; this.mtime = mtime; }
    }

    /** What a run found that the screen can draw: faces (PhotoQuality.Q.face layout) and eye patches. */
    public static final class Shown {
        public float[] faces;                                  // x, y, eye distance (fractions), eyes-open p, confidence
        public final List<int[]> patches = new ArrayList<int[]>();   // ARGB, EyeState.PW x EyeState.PH each
        public final List<String> patchLabels = new ArrayList<String>();
        public FileItem file;                                  // "Picture category": the picture as the sorter left it
        public final List<Option> options = new ArrayList<Option>();   // "Rules": what the plan would suggest for it
        public final List<String> matched = new ArrayList<String>();   // "Rules": names of the rules that match
        // "Mirage verdict": both algorithms' category and the plan's options (v3 null when Mirage did not run)
        public PhotoCategory.Result v2, v3;
        public final List<Option> v2Options = new ArrayList<Option>(), v3Options = new ArrayList<Option>();
        public String v3Note;
        public long v3Ms;
    }

    // ------------------------------------------------------------------ files the Lab makes of picked pictures
    // A picked picture is copied into the app's own storage as p<slot>.<ext>; the slots (0..max-1) are reused. These small
    // rules are here, not in the screen, so they are tested on the desktop.

    /** The slot in a copy's file name (p<slot>.<ext>); -1 if the path is not one of those copies. */
    public static int slotOf(String path) {
        String n = path.substring(path.lastIndexOf('/') + 1);
        int dot = n.indexOf('.');
        if (n.length() < 2 || n.charAt(0) != 'p' || dot < 2) return -1;
        try { return Integer.parseInt(n.substring(1, dot)); } catch (NumberFormatException e) { return -1; }
    }

    /** The lowest slot below max that no picked picture uses and nobody has reserved; -1 if all are taken. */
    public static int freeSlot(java.util.Collection<String> usedPaths, java.util.Collection<Integer> reserved, int max) {
        java.util.Set<Integer> taken = new java.util.HashSet<Integer>(reserved);
        for (String p : usedPaths) taken.add(slotOf(p));
        for (int i = 0; i < max; i++) if (!taken.contains(i)) return i;
        return -1;
    }

    /**
     * How to treat a picked picture, from its file name when the name says where it came from: WhatsApp's own names for
     * received images (IMG-20261105-WA0007.jpg) and the phone's screenshot names. null when the name does not say.
     */
    public static String areaFromName(String name) {
        if (name == null) return null;
        String n = name.toLowerCase(Locale.ROOT);
        if (n.matches("img-\\d{8}-wa\\d+.*\\.(jpe?g|webp|png)")) return "wa_image";
        if (n.startsWith("screenshot") || n.startsWith("screen shot") || n.startsWith("screen_shot")) return "screenshot";
        return null;
    }

    /** File name of a slot's copy; the extension is kept (the decoder and the log show it) but only if it is plain letters and digits. */
    public static String slotName(int slot, String ext) {
        String e = ext == null ? "" : ext.toLowerCase(Locale.ROOT);
        if (!e.matches("[a-z0-9]{1,5}")) e = "jpg";
        return "p" + slot + "." + e;
    }

    static final class Img { int[] px, l; int w, h, ow, oh; long ms; }

    static Img load(Platform pf, Pic p, int edge, Out o) {
        long t0 = System.nanoTime();
        int[] d = new int[4];
        int[] px = decode(pf, p.path, p.size, edge, d, "the picture", o);
        if (px == null) return null;
        Img m = new Img();
        m.px = px; m.l = Sorter.luma(px); m.w = d[2]; m.h = d[3]; m.ow = d[0]; m.oh = d[1];
        m.ms = (System.nanoTime() - t0) / 1000000;
        o.line(f("  decoded %d x %d (original %d x %d, upright) in %d ms", m.w, m.h, m.ow, m.oh, m.ms));
        return m;
    }

    /**
     * The one place where the Lab decodes a picture, for every tool. Returns the ARGB pixels, or null after writing why
     * not: file facts, the first bytes, and what the phone's decoder said. A decode that only worked through a fallback
     * says so. pickedSize is the size the picker reported (-1 = unknown); what names the picture in the message.
     */
    static int[] decode(Platform pf, String path, long pickedSize, int edge, int[] dims, String what, Out o) {
        int[] px = null; Throwable err = null;
        try { px = pf.argb(path, edge, dims); } catch (Throwable t) { err = t; }
        if (px != null) {
            String note = pf.decodeNote();
            if (note != null) o.line("  note: " + note);
            return px;
        }
        o.line("  ! could not decode " + what + " at " + edge + " px");
        for (String l : whyNot(pf, path, pickedSize, err)) o.line("    " + l);
        return null;
    }

    /** Why a file did not decode, in plain lines for the log. */
    static List<String> whyNot(Platform pf, String path, long pickedSize, Throwable err) {
        List<String> r = new ArrayList<String>();
        java.io.File file = new java.io.File(path);
        r.add("file: " + path);
        if (!file.exists()) {
            r.add("the file is not there (missing or deleted)");
            if (path.contains("/cache/") || slotOf(path) >= 0) r.add("this was a copy the Lab made in the app's storage (Android deletes app cache files when storage runs low). Pick the picture again");
        } else if (file.isDirectory()) {
            r.add("this is a folder, not a file");
        } else if (!file.canRead()) {
            r.add("the file exists (" + file.length() + " bytes) but this app may not read it");
        } else {
            long len = file.length();
            r.add("the file exists, " + len + " bytes, readable");
            if (len == 0) r.add("it is empty: the copy or the download did not finish");
            else {
                if (pickedSize >= 0 && pickedSize != len) r.add("the picker reported " + pickedSize + " bytes but " + len + " are here: the copy is incomplete or the file changed");
                String type = Classifier.magic(path, len);
                r.add("first bytes: " + firstBytes(path) + " -> looks like " + type);
                String ext = ext(path);
                if (!type.equals("jpeg") && !type.equals("png") && !type.equals("webp") && !type.equals("heic") && !type.equals("avif"))
                    r.add("this is not a picture format the app reads (" + type + ")");
                else if (!ext.isEmpty() && !sameKind(ext, type)) r.add("the name ends in ." + ext + " but the bytes say " + type);
                if (type.equals("heic") || type.equals("avif")) r.add(type.toUpperCase(Locale.ROOT) + " needs a decoder for it on this phone");
            }
        }
        String note = pf == null ? null : pf.decodeNote();
        if (note != null) r.add("decoder: " + note);
        if (err != null) r.add("error: " + err);
        return r;
    }

    private static String ext(String path) {
        int i = path.lastIndexOf('.');
        return i < 0 || path.indexOf('/', i) >= 0 ? "" : path.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    private static boolean sameKind(String ext, String type) {
        if (ext.equals("jpg") || ext.equals("jpeg") || ext.equals("jpe") || ext.equals("jfif")) return type.equals("jpeg");
        if (ext.equals("heif")) return type.equals("heic");
        return ext.equals(type);
    }

    static String firstBytes(String path) {
        java.io.InputStream in = null;
        try {
            in = new java.io.FileInputStream(path);
            byte[] b = new byte[16]; int n = in.read(b);
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < Math.max(0, n); i++) s.append(i == 0 ? "" : " ").append(String.format(Locale.US, "%02x", b[i] & 0xff));
            return n <= 0 ? "(none)" : s.toString();
        } catch (java.io.IOException e) { return "(unreadable: " + e.getMessage() + ")"; }
        finally { if (in != null) try { in.close(); } catch (java.io.IOException ignored) {} }
    }

    static String f(String fmt, Object... a) { return String.format(Locale.US, fmt, a); }

    // ------------------------------------------------------------------ faces
    /** Why a detected face is or is not counted (same rules as PhotoQuality.analyse). */
    static String verdict(float[] raw, int i, int w, int h, double biggest) {
        double mx = raw[i], my = raw[i + 1], d = raw[i + 2], c = raw[i + 3];
        if (c < PhotoQuality.MIN_FACE_CONFIDENCE) return "ignored (score below " + PhotoQuality.MIN_FACE_CONFIDENCE + ")";
        if (d < 6 || mx < 0 || my < 0 || mx >= w || my >= h) return "ignored (too small or outside)";
        if (d < PhotoQuality.BACKGROUND * biggest) return "ignored (far smaller than the main face: a bystander)";
        return null;
    }

    static double biggest(float[] raw) {
        double b = 0;
        for (int i = 0; i + Faces.F - 1 < raw.length; i += Faces.F) if (raw[i + 3] >= PhotoQuality.MIN_FACE_CONFIDENCE) b = Math.max(b, raw[i + 2]);
        return b;
    }

    static float[] shown(Img m, float[] raw, int i, double pOpen) {
        float turned = Faces.hasMouth(raw, i) ? (Smile.facing(raw, i) ? 1f : 0f) : Float.NaN;
        return new float[]{raw[i] / m.w, raw[i + 1] / m.h, raw[i + 2] / m.w, (float) pOpen, raw[i + 3], (float) Smile.probability(m.l, m.w, m.h, raw, i), turned};
    }

    static double open(Img m, float[] raw, int i) { return EyeState.openProbability(m.l, m.w, m.h, raw[i + 4], raw[i + 5], raw[i + 6], raw[i + 7]); }

    /** Face detection exactly as the photo-quality check runs it (1280 px picture, YuNet, score >= MIN_FACE_CONFIDENCE). */
    public static Shown faces(Platform pf, Pic p, Out o) {
        o.line("FACE DETECTION (as used to pick the best shot) — " + p.name);
        Shown sh = new Shown();
        Img m = load(pf, p, Scanner.QUALITY_EDGE, o);
        if (m == null) return sh;
        long t0 = System.nanoTime();
        float[] raw = pf.faces(p.path, m.px, m.w, m.h);
        long ms = (System.nanoTime() - t0) / 1000000;
        if (raw == null) { o.line("  ! the face detector is not available on this phone"); return sh; }
        o.line(f("  detector (YuNet, on a copy at most %d px; candidates scoring %.2f-%.2f looked at again on a full-resolution crop) returned %d face(s) in %d ms",
                Faces.DETECT_EDGE, Faces.LOOK_AGAIN, PhotoQuality.MIN_FACE_CONFIDENCE, raw.length / Faces.F, ms));
        double big = biggest(raw);
        List<float[]> kept = new ArrayList<float[]>();
        for (int i = 0; i + Faces.F - 1 < raw.length; i += Faces.F) {
            String why = verdict(raw, i, m.w, m.h, big);
            o.line(f("  face %d: eyes at (%.0f, %.0f) and (%.0f, %.0f), between them (%.1f%%, %.1f%%), %.1f px apart (%.1f%% of width), score %.2f -> %s",
                    i / Faces.F + 1, raw[i + 4], raw[i + 5], raw[i + 6], raw[i + 7], 100 * raw[i] / m.w, 100 * raw[i + 1] / m.h, raw[i + 2], 100 * raw[i + 2] / m.w, raw[i + 3],
                    why == null ? "counted" : why));
            if (why == null) kept.add(shown(m, raw, i, open(m, raw, i)));
        }
        if (kept.isEmpty()) o.line("  => no face counted: this picture is judged on sharpness and light only");
        float[] old = null;
        try { old = pf.otherFaces(p.path, m.px, m.w, m.h); } catch (Throwable ignored) {}
        if (old != null) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i + Faces.F - 1 < old.length; i += Faces.F)
                b.append(f(" [(%.1f%%, %.1f%%), eyes %.0f px apart, conf %.2f]", 100 * old[i] / m.w, 100 * old[i + 1] / m.h, old[i + 2], old[i + 3]));
            o.line(f("  for comparison, %s finds %d:%s", pf.otherFacesName(), old.length / Faces.F, b));
        }
        sh.faces = flat(kept);
        return sh;
    }

    /** The detector on other sizes and on the picture turned a little, and the old detector: shows what changes the answer. */
    public static Shown facesDetailed(Platform pf, Pic p, Out o) {
        o.line("FACE DETECTION, SIZES AND TILTS — " + p.name);
        Shown best = new Shown();
        int bestN = -1;
        for (int edge : new int[]{640, 1280, 2048}) {
            Img m = load(pf, p, edge, o);
            if (m == null) continue;
            for (int deg : edge == 1280 ? new int[]{0, -20, -10, 10, 20} : new int[]{0}) {
                int[] px = deg == 0 ? m.px : rotate(m.px, m.w, m.h, deg);
                long t0 = System.nanoTime();
                float[] raw = pf.faces(p.path, px, m.w, m.h);
                long ms = (System.nanoTime() - t0) / 1000000;
                if (raw == null) { o.line("  ! the face detector is not available on this phone"); return best; }
                StringBuilder b = new StringBuilder();
                int n = Faces.count(raw);
                for (int i = 0; i + Faces.F - 1 < raw.length; i += Faces.F) b.append(f(" [eyes %.0f px apart, score %.2f]", raw[i + 2], raw[i + 3]));
                o.line(f("  up to %4d px, turned %+3d°: %d face(s) with score >= %.1f, %d ms%s%s", edge, deg, n, PhotoQuality.MIN_FACE_CONFIDENCE, ms, b,
                        edge == 1280 && deg == 0 ? "   <- what the app uses" : ""));
                if (deg == 0 && n > bestN) {                        // overlay: faces found without turning, at the size that found most
                    bestN = n;
                    List<float[]> kept = new ArrayList<float[]>();
                    for (int i = 0; i + Faces.F - 1 < raw.length; i += Faces.F) if (raw[i + 3] >= PhotoQuality.MIN_FACE_CONFIDENCE) kept.add(shown(m, raw, i, open(m, raw, i)));
                    best.faces = flat(kept);
                }
                if (edge == 1280 && deg == 0) {
                    float[] old = null;
                    try { old = pf.otherFaces(p.path, px, m.w, m.h); } catch (Throwable ignored) {}
                    if (old != null) {
                        StringBuilder ob = new StringBuilder();
                        for (int i = 0; i + Faces.F - 1 < old.length; i += Faces.F) ob.append(f(" [(%.1f%%, %.1f%%), conf %.2f]", 100 * old[i] / m.w, 100 * old[i + 1] / m.h, old[i + 3]));
                        o.line(f("  up to 1280 px with %s: %d face(s)%s", pf.otherFacesName(), old.length / Faces.F, ob));
                    }
                }
            }
        }
        return best;
    }

    /** Turns a picture by deg degrees around its centre (same size, edges filled grey). */
    static int[] rotate(int[] px, int w, int h, double deg) {
        double a = Math.toRadians(deg), c = Math.cos(a), s = Math.sin(a), cx = w / 2.0, cy = h / 2.0;
        int[] o = new int[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                double sx = c * (x - cx) + s * (y - cy) + cx, sy = -s * (x - cx) + c * (y - cy) + cy;
                int ix = (int) Math.round(sx), iy = (int) Math.round(sy);
                o[y * w + x] = ix >= 0 && iy >= 0 && ix < w && iy < h ? px[iy * w + ix] : 0xFF808080;
            }
        return o;
    }

    // ------------------------------------------------------------------ eyes
    /** Eyes open / closed for every counted face, with each eye, each small shift, and the patches the model saw. */
    public static Shown eyes(Platform pf, Pic p, Out o) {
        o.line("EYES OPEN OR CLOSED — " + p.name);
        Shown sh = new Shown();
        Img m = load(pf, p, Scanner.QUALITY_EDGE, o);
        if (m == null) return sh;
        float[] raw = pf.faces(p.path, m.px, m.w, m.h);
        if (raw == null) { o.line("  ! the face detector is not available on this phone"); return sh; }
        double big = biggest(raw);
        List<float[]> kept = new ArrayList<float[]>();
        int k = 0;
        for (int i = 0; i + Faces.F - 1 < raw.length; i += Faces.F) {
            if (verdict(raw, i, m.w, m.h, big) != null) continue;
            k++;
            double x1 = raw[i + 4], y1 = raw[i + 5], x2 = raw[i + 6], y2 = raw[i + 7], d = raw[i + 2], mx = raw[i], my = raw[i + 1];
            StringBuilder shifts = new StringBuilder();
            for (double[] s : EyeState.SHIFTS) {
                double dx = s[0] * d, dy = s[1] * d, sc = s[2];
                double l = EyeState.eye(m.l, m.w, m.h, mx + (x1 - mx) * sc + dx, my + (y1 - my) * sc + dy, d * sc, false),
                       r = EyeState.eye(m.l, m.w, m.h, mx + (x2 - mx) * sc + dx, my + (y2 - my) * sc + dy, d * sc, true);
                shifts.append(f(" %.2f/%.2f", l, r));
            }
            double pOpen = open(m, raw, i);
            o.line(f("  face %d (eyes at (%.0f, %.0f) and (%.0f, %.0f), %.0f px apart, score %.2f): eyes-open probability %.2f -> %s", k, x1, y1, x2, y2, d, raw[i + 3], pOpen,
                    pOpen >= PhotoQuality.OPEN ? "EYES OPEN" : "EYES CLOSED"));
            o.line("    left/right eye at the 7 positions tried (centre, up, down, left, right, smaller, larger):" + shifts);
            o.line(f("    counts towards the score as %.2f of a face (0 below p=0.2, full above p=0.8)", PhotoQuality.openness(pOpen)));
            if (Faces.hasMouth(raw, i)) {
                double sm = Smile.probability(m.l, m.w, m.h, raw, i);
                double[] t = Smile.turn(raw, i);
                o.line(f("    smile probability %.2f -> %s; nose %s%.2f eye distances to the side, %.0f%% of the way down to the mouth -> %s",
                        sm, sm >= Smile.SMILING ? "SMILING" : "NOT SMILING", t == null ? "" : "", t == null ? 0 : t[0], t == null ? 0 : 100 * t[1],
                        Smile.facing(raw, i) ? (pOpen >= PhotoQuality.OPEN ? "LOOKING AT THE CAMERA" : "turned to the camera, but eyes closed") : "TURNED AWAY"));
                o.line(f("    (turned to the camera: nose at most %.2f to the side and %.0f-%.0f%% of the way down)", Smile.MAX_TURN, 100 * Smile.MIN_NOSE, 100 * Smile.MAX_NOSE));
            } else o.line("    smile and head turn: not known (this detector gives no mouth positions)");
            for (int e = 0; e < 2; e++) {
                double ex = e == 0 ? x1 : x2, ey = e == 0 ? y1 : y2;
                sh.patches.add(gray(EyeState.patch(m.l, m.w, m.h, ex, ey, d, e == 1)));
                sh.patchLabels.add("face " + k + (e == 0 ? " left eye " : " right eye ") + f("%.2f", EyeState.eye(m.l, m.w, m.h, ex, ey, d, e == 1)));
            }
            kept.add(shown(m, raw, i, pOpen));
        }
        if (k == 0) o.line("  => no face counted, so eyes cannot be checked");
        sh.faces = flat(kept);
        return sh;
    }

    static int[] gray(double[] p) {
        int[] o = new int[p.length];
        for (int i = 0; i < p.length; i++) { int v = (int) Math.max(0, Math.min(255, Math.round(p[i]))); o[i] = 0xFF000000 | v << 16 | v << 8 | v; }
        return o;
    }

    // ------------------------------------------------------------------ sharpness and light
    public static Shown sharpness(Platform pf, Pic p, Out o) {
        o.line("SHARPNESS — " + p.name);
        Shown sh = new Shown();
        Img m = load(pf, p, Scanner.QUALITY_EDGE, o);
        if (m == null) return sh;
        o.line(f("  focus (used to compare near-identical shots): %.3f   [90th percentile of Laplacian variance / variance, 64 px tiles, 1280 px]", PhotoQuality.sharpness(m.l, m.w, m.h)));
        Img k = load(pf, p, Sorter.EDGE, o);
        if (k != null) {
            o.line(f("  blur score (used for 'possibly blurry' and when shots were not measured): %.1f   [90th percentile Laplacian variance, 1024 px]",
                    ImageFeatures.sharpness(k.l, k.w, k.h)));
            o.line("  'possibly blurry' needs a blur score below " + UnitBuilder.BLUR_REL + " x the median of all your camera photos");
        }
        float[] raw = pf.faces(p.path, m.px, m.w, m.h);
        List<float[]> kept = new ArrayList<float[]>();
        double big = raw == null ? 0 : biggest(raw);
        if (raw != null) for (int i = 0; i + Faces.F - 1 < raw.length; i += Faces.F) if (verdict(raw, i, m.w, m.h, big) == null) {
            double[] st = PhotoQuality.faceStats(m.l, m.w, m.h, raw[i], raw[i + 1], raw[i + 2]);
            o.line(f("  face %d focus: %.3f (brightness %.0f)", kept.size() + 1, st[0], st[1]));
            kept.add(shown(m, raw, i, open(m, raw, i)));
        }
        if (kept.isEmpty()) o.line("  no face counted: only the whole picture's focus is used");
        sh.faces = flat(kept);
        return sh;
    }

    public static Shown lighting(Platform pf, Pic p, Out o) {
        o.line("LIGHTING — " + p.name);
        Img m = load(pf, p, Scanner.QUALITY_EDGE, o);
        if (m == null) return new Shown();
        PhotoQuality.Q q = PhotoQuality.analyse(m.l, m.w, m.h, pf.faces(p.path, m.px, m.w, m.h));
        double hi = 8 * Math.max(0, q.clipHi - 0.005), lo = 6 * Math.max(0, q.clipLo - 0.01),
               mean = (q.meanLuma < 118 ? 1.2 : 0.6) * Math.max(0, Math.abs(q.meanLuma - 118) - 40) / 118,
               face = q.faceLuma >= 0 ? 0.8 * Math.max(0, Math.abs(q.faceLuma - 140) - 25) / 115 : 0;
        o.line(f("  average brightness %.0f / 255; blown out (>=250) %.2f%%; black (<=5) %.2f%%; faces' brightness %s",
                q.meanLuma, 100 * q.clipHi, 100 * q.clipLo, q.faceLuma >= 0 ? f("%.0f", q.faceLuma) : "no face"));
        o.line(f("  penalties: blown out %.3f + black %.3f + too dark/bright %.3f + face %.3f = %.3f", hi, lo, mean, face, hi + lo + mean + face));
        o.line(f("  lighting score = 1 / (1 + penalties) = %.3f   (1 = perfect)", q.exposure()));
        Shown sh = new Shown();
        sh.faces = q.faces > 0 ? q.face : null;
        return sh;
    }

    // ------------------------------------------------------------------ the full score and the best shot
    public static PhotoQuality.Q quality(Platform pf, Pic p, Out o) {
        Img m = load(pf, p, Scanner.QUALITY_EDGE, o);
        if (m == null) return null;
        long t0 = System.nanoTime();
        PhotoQuality.Q q = PhotoQuality.analyse(m.l, m.w, m.h, pf.faces(p.path, m.px, m.w, m.h));
        o.line(f("  measured in %d ms: faces %d (eyes open in %d), eyes %s, face focus %s, focus %.3f, lighting %.3f",
                (System.nanoTime() - t0) / 1000000, q.faces, q.openFaces, q.eyes < 0 ? "-" : f("%.2f", q.eyes),
                q.faceSharp < 0 ? "-" : f("%.3f", q.faceSharp), q.sharp, q.exposure()));
        return q;
    }

    /** Ranks the picked pictures as one group of near-identical shots, with every part of every score. */
    public static Shown best(Platform pf, List<Pic> pics, Out o) {
        o.line("BEST SHOT AMONG " + pics.size() + " PICTURES");
        Shown sh = new Shown();
        if (pics.size() < 2) { o.line("  pick at least two pictures"); return sh; }
        List<PhotoQuality.Q> qs = new ArrayList<PhotoQuality.Q>();
        List<String> failed = new ArrayList<String>();
        for (Pic p : pics) {
            o.line(" " + p.name);
            PhotoQuality.Q q = quality(pf, p, o);
            if (q == null) failed.add(p.name); else qs.add(q);        // go on: every picture that cannot be measured gets its reason in the log
        }
        if (!failed.isEmpty()) {
            o.line("  ! cannot rank: " + failed.size() + " of " + pics.size() + " pictures could not be measured (" + String.join(", ", failed)
                    + "); the app would then keep the one with the highest blur score");
            return sh;
        }
        double[][] t = PhotoQuality.terms(qs);
        double[] s = PhotoQuality.scores(qs);
        int b = PhotoQuality.best(qs);
        o.line("  score parts: " + String.join(" | ", PhotoQuality.TERMS));
        for (int i = 0; i < pics.size(); i++)
        {
            StringBuilder parts = new StringBuilder();
            for (double x : t[i]) parts.append(f(" %6.3f", x));
            o.line(f("  %s %-28s %6.3f =%s", i == b ? "★" : " ", cut(pics.get(i).name, 28), s[i], parts));
        }
        o.line("  => keep " + pics.get(b).name);
        for (int i = 0; i < pics.size(); i++) if (i != b) {
            List<String> r = PhotoQuality.reasons(qs.get(b), qs.get(i));
            o.line("     vs " + pics.get(i).name + ": " + (r.isEmpty() ? "practically the same shot" : String.join(", ", r)));
        }
        int maxFaces = 0; for (PhotoQuality.Q q : qs) maxFaces = Math.max(maxFaces, q.faces);
        if (maxFaces == 0) o.line("  note: no face was counted in any of them, so only focus and lighting decided");
        sh.faces = qs.get(b).faces > 0 ? qs.get(b).face : null;
        return sh;
    }

    // ------------------------------------------------------------------ duplicates
    /** Would the scan put these pictures in one group of near-identical shots? Pairwise, with the reasons. */
    public static void nearDuplicates(Platform pf, List<Pic> pics, Out o) {
        o.line("NEAR-DUPLICATE CHECK (" + pics.size() + " pictures)");
        if (pics.size() < 2) { o.line("  pick at least two pictures"); return; }
        long[] h = new long[pics.size()]; int[][] dims = new int[pics.size()][];
        int failed = 0;
        for (int i = 0; i < pics.size(); i++) {
            o.line(" " + pics.get(i).name);
            Img m = load(pf, pics.get(i), Sorter.EDGE, o);
            if (m == null) { failed++; continue; }
            h[i] = ImageFeatures.phash(m.l, m.w, m.h);
            dims[i] = new int[]{m.ow, m.oh};
            o.line(f("  perceptual hash %016x", h[i]));
        }
        if (failed > 0) { o.line("  ! cannot compare: " + failed + " of " + pics.size() + " pictures could not be decoded (reasons above)"); return; }
        o.line("  rule: same size, taken within " + UnitBuilder.BURST_WINDOW_MS / 60000 + " min, hash differs in <= " + UnitBuilder.NEAR_DUP_BITS
                + " of 63 bits (WhatsApp copy of a camera photo: <= " + UnitBuilder.SENT_MATCH_BITS + " bits, same shape)");
        for (int i = 0; i < pics.size(); i++)
            for (int j = i + 1; j < pics.size(); j++) {
                int bits = ImageFeatures.hamming(h[i], h[j]);
                long dt = Math.abs(pics.get(i).mtime - pics.get(j).mtime);
                boolean size = dims[i][0] == dims[j][0] && dims[i][1] == dims[j][1], time = dt <= UnitBuilder.BURST_WINDOW_MS, look = bits <= UnitBuilder.NEAR_DUP_BITS;
                o.line(f("  %s ~ %s: %d bits apart (%s), %s apart in time (%s), size %s -> %s", cut(pics.get(i).name, 22), cut(pics.get(j).name, 22), bits,
                        look ? "looks the same" : "looks different", dur(dt), time ? "ok" : "too far", size ? "same" : "different",
                        size && time && look ? "SAME GROUP" : "not grouped directly"));
            }
        o.line("  note: the scan links chains — A~B and B~C put A, B and C in one group even if A and C differ more");
    }

    public static void exactDuplicates(List<Pic> pics, Out o) {
        o.line("EXACT DUPLICATE CHECK (" + pics.size() + " pictures)");
        String[] hs = new String[pics.size()];
        for (int i = 0; i < pics.size(); i++) {
            long t0 = System.nanoTime();
            hs[i] = Scanner.fullHash(pics.get(i).path);
            if (hs[i] == null) {
                o.line("  ! " + pics.get(i).name + ": could not read the file");
                for (String l : whyNot(null, pics.get(i).path, pics.get(i).size, null)) o.line("    " + l);
                continue;
            }
            o.line(f("  %s: %d bytes, SHA-256 %s (%d ms)", pics.get(i).name, pics.get(i).size, hs[i], (System.nanoTime() - t0) / 1000000));
        }
        boolean any = false;
        for (int i = 0; i < pics.size(); i++) for (int j = i + 1; j < pics.size(); j++)
            if (hs[i] != null && hs[i].equals(hs[j])) { o.line("  IDENTICAL: " + pics.get(i).name + " = " + pics.get(j).name); any = true; }
        if (!any) o.line("  no two pictures are byte-for-byte identical");
    }

    // ------------------------------------------------------------------ sorting, codes, text
    public static Shown category(Platform pf, Pic p, long now, Out o) {
        o.line("PICTURE CATEGORY — " + p.name + " (treated as " + p.area + ")");
        Shown sh = new Shown();
        FileItem f = itemFor(p);
        Img m = load(pf, p, Sorter.EDGE, o);
        if (m == null) return sh;
        int[] d = {m.ow, m.oh, m.w, m.h};
        Sorter.Prep prep = Sorter.measure(pf, f, m.px, d);
        ImageSignals.S s = prep.s;
        o.line(f("  brightness %.0f, contrast %.1f, colourful %.1f, dark %.1f%%, glare %.1f%%, paper-like %.1f%%, flat (screen) %.1f%%, focus %.3f (sharpest parts %.3f)",
                s.meanLuma, s.contrast, s.colorful, 100 * s.darkFrac, 100 * s.glare, 100 * s.paper, 100 * s.flat, s.sharp, s.peakSharp));
        o.line(f("  text-like marks %d in %d lines covering %.2f%% (letter height %.1f%% of the picture, big lettering %.0f%% of the width)",
                s.textBlobs, s.textLines, 100 * s.textArea, 100 * s.textHeight, 100 * s.bigText));
        o.line(pageLine(s));
        o.line("  looks like a page of paper? " + (s.page() ? "yes (handwritten or printed page, no text reading needed)" : "no: " + s.pageFail()));
        o.line("  code: " + (f.code == null ? "none" : f.code) + "; faces counted: " + (f.faces < 0 ? "not checked" : String.valueOf(f.faces))
                + (f.eyeFaces > 0 ? "; eyes open on " + f.eyesOpen + " of " + f.eyeFaces + " faces checked" : f.faces > 0 ? "; eyes not checked (faces too small or far in the background)" : ""));
        if (f.faces > 0 || f.faceEdge > 0)
            o.line("  faces not sure of (score below " + Faces.SURE + ", kept only because the bigger copy found them too): " + f.facesUnsure
                    + "; cut off by the edge: " + (f.faceEdge < 0 ? "not known" : String.valueOf(f.faceEdge))
                    + (f.facesUnsure > 0 && f.facesUnsure >= f.faces ? " (if Mirage names nobody, they are not counted)" : ""));
        o.line("  card or paper held up? " + (PhotoCategory.cardLike(f, s) ? "yes" + (f.faces > 0 ? " (with a face: only an ID document verdict from the text counts)" : " (three or more lines of print)")
                : "no" + (PhotoCategory.cardCandidate(s) ? " (paper and print, but no face and fewer than 3 lines)" : f(" (needs paper-like 20%%+, 2+ lines, 8+ marks)"))));
        boolean read = PhotoCategory.worthReading(f, s);
        o.line("  accidental shot? " + PhotoCategory.accidental(s) + shakenNote(s) + "; worth reading the text? " + read);
        TextRules.Verdict v = null;
        if (read) v = readAndJudge(pf, f, s, prep.aspect, now, o);
        PhotoCategory.Result r = PhotoCategory.classify(f, s, f.code, v, f.faces);
        o.line("  => " + PhotoCategory.label(r.category) + (r.why.isEmpty() ? "" : "  (" + r.why + ")") + (r.date > 0 ? "; date " + Report.day(r.date) : ""));
        f.category = f.v2Category = r.category; f.catDate = f.v2Date = r.date; f.textPending = read && v == null;
        if (f.faceSize > 0 || f.smiling >= 0)
            o.line(f("  people: biggest face %.1f%% of the short side apart at the eyes (selfie from %.0f%%); smiling %s, looking at the camera %s",
                    100 * Math.max(0, f.faceSize), 100 * Scene.SELFIE_FACE, f.smiling < 0 ? "not known" : f.smiling + " of " + f.eyeFaces,
                    f.looking < 0 ? "not known" : f.looking + " of " + f.eyeFaces));
        sceneLines(pf, f, o);
        tagLines(f, now, o);
        sh.file = f;
        return sh;
    }

    /** The picked picture as a scan would list it (path, area, file type, date taken, Motion Photo video). */
    static FileItem itemFor(Pic p) {
        FileItem f = new FileItem(p.rel != null ? p.rel : p.area.equals("screenshot") ? "Pictures/Screenshots/" + p.name : "Lab/" + p.name, p.path, p.size, p.mtime);
        f.area = p.area; f.type = p.type != null ? p.type : p.name.toLowerCase(Locale.ROOT).endsWith(".png") ? "png" : "jpeg";
        f.taken = "jpeg".equals(f.type) ? PhotoMeta.taken(p.path, java.util.TimeZone.getDefault()) : 0;    // date taken, Motion Photo: as in a scan
        if ("camera".equals(f.area)) try { f.motionBytes = com.storageplanner.tools.MotionPhoto.find(new java.io.File(p.path)).videoBytes(); } catch (Throwable t) { f.motionBytes = -1; }
        return f;
    }

    /**
     * The offline models on one picture, whatever its category: the scene network (its 5 likeliest ImageNet classes,
     * the share of each scene group, the sky share, the scene it gives), the aesthetic score, and for every counted
     * face the smile probability and whether the head is turned to the camera.
     */
    public static Shown models(Platform pf, Pic p, Out o) {
        o.line("SCENE, AESTHETIC SCORE, SMILES — " + p.name);
        Shown sh = new Shown();
        SceneNet net;
        try { net = pf.sceneNet(); } catch (Throwable t) { net = null; }
        if (net == null) o.line("  ! the scene network is not available");
        else {
            int[] dims = new int[4];
            int[] px;
            try { px = pf.argb(p.path, Sorter.SCENE_EDGE, dims); } catch (Throwable t) { px = null; }
            if (px == null) o.line("  ! could not decode the picture" + (pf.decodeNote() == null ? "" : ": " + pf.decodeNote()));
            else {
                long t0 = System.nanoTime();
                SceneNet.Out out = net.run(px, dims[2], dims[3]);
                long ms = (System.nanoTime() - t0) / 1000000;
                float[] pr = SceneNet.probabilities(out.logits);
                o.line(f("  scene network: %d ms on a %d x %d copy squeezed to %d x %d", ms, dims[2], dims[3], SceneNet.SIZE, SceneNet.SIZE));
                Integer[] idx = new Integer[pr.length];
                for (int i = 0; i < idx.length; i++) idx[i] = i;
                final float[] pp = pr;
                java.util.Arrays.sort(idx, new java.util.Comparator<Integer>() { public int compare(Integer x, Integer y) { return Float.compare(pp[y], pp[x]); } });
                float[] g = Scene.shares(pr);
                for (int k = 0; k < 5; k++) {
                    int c = idx[k];
                    String grp = "no group";
                    float[] one = new float[pr.length]; one[c] = 1;
                    float[] gs = Scene.shares(one);
                    for (int j = 0; j < gs.length; j++) if (gs[j] > 0) grp = Scene.GROUPS[j];
                    o.line(f("    %d. %s %.1f%% (%s)", k + 1, ImageNetClasses.name(c), 100 * pr[c], grp));
                }
                StringBuilder b = new StringBuilder();
                for (int j = 0; j < g.length; j++) b.append(f(" %s %.0f%%", Scene.GROUPS[j], 100 * g[j]));
                int sw = Math.max(1, (int) Math.round(dims[2] * Math.min(1.0, 96.0 / Math.max(dims[2], dims[3]))));
                int shh = Math.max(1, (int) Math.round(dims[3] * Math.min(1.0, 96.0 / Math.max(dims[2], dims[3]))));
                double sky = Scene.sky(sw == dims[2] ? px : Sorter.shrink(px, dims[2], dims[3], sw, shh), sw, shh);
                o.line("  groups:" + b + f("; sky %.0f%% of the picture", 100 * sky));
                String grp = Scene.group(g);
                o.line("  => from the network: " + (grp != null ? grp : sky >= Scene.MIN_SKY ? Scene.SKY : Scene.OTHER)
                        + f(" (a group needs %.0f%%, sky %.0f%%; a paper or card is \"document\" and a close face \"selfie\" first, see Picture category)",
                        100 * Scene.MIN_SHARE, 100 * Scene.MIN_SKY));
                double a = Aesthetic.score(out.features);
                o.line(f("  aesthetic score %.1f of 10 (%s; an average photo is about 5, spoiled ones 3.2-3.9)", a, Aesthetic.words(a)));
            }
        }
        Img m = load(pf, p, Scanner.QUALITY_EDGE, o);
        if (m == null) return sh;
        float[] raw = pf.faces(p.path, m.px, m.w, m.h);
        if (raw == null) { o.line("  ! the face detector is not available"); return sh; }
        double big = biggest(raw);
        List<float[]> kept = new ArrayList<float[]>();
        int k = 0;
        for (int i = 0; i + Faces.F - 1 < raw.length; i += Faces.F) {
            if (verdict(raw, i, m.w, m.h, big) != null) continue;
            k++;
            double pOpen = open(m, raw, i);
            if (!Faces.hasMouth(raw, i)) { o.line(f("  face %d: smile and head turn not known (no mouth positions from this detector)", k)); continue; }
            double sm = Smile.probability(m.l, m.w, m.h, raw, i);
            double[] t = Smile.turn(raw, i);
            boolean facing = Smile.facing(raw, i);
            o.line(f("  face %d (eyes %.0f px apart): smile %.2f -> %s; nose %.2f eye distances to the side, %.0f%% of the way down to the mouth -> %s; eyes open %.2f -> %s",
                    k, raw[i + 2], sm, sm >= Smile.SMILING ? "SMILING" : "not smiling", t == null ? 0 : t[0], t == null ? 0 : 100 * t[1],
                    facing ? "turned to the camera" : "turned away", pOpen, facing && pOpen >= PhotoQuality.OPEN ? "LOOKING AT THE CAMERA" : "not looking"));
            kept.add(shown(m, raw, i, pOpen));
        }
        if (k == 0) o.line("  no face counted");
        sh.faces = flat(kept);
        return sh;
    }

    /** What the photo shows and its aesthetic score, as the scan measures them (photos only). */
    static void sceneLines(Platform pf, FileItem f, Out o) {
        if (!Sorter.sceneWorthy(f)) { o.line("  scene network: not run (" + (Scene.document(f.category) ? "a paper or card: scene document" : "not a photo") + ")"); return; }
        SceneNet net;
        try { net = pf.sceneNet(); } catch (Throwable t) { net = null; }
        if (net == null) { o.line("  ! the scene network is not available"); return; }
        int[] dims = new int[4];
        int[] px;
        try { px = pf.argb(f.abs, Sorter.SCENE_EDGE, dims); } catch (Throwable t) { px = null; }
        if (px == null) return;
        long t0 = System.nanoTime();
        Sorter.measureScene(net, f, px, dims[2], dims[3]);
        StringBuilder b = new StringBuilder();
        for (int g = 0; g < Scene.GROUPS.length; g++) b.append(f(" %s %.0f%%", Scene.GROUPS[g], 100 * f.scene[g]));
        o.line(f("  scene network (%d ms):%s; sky %.0f%% of the picture -> scene %s (a group needs %.0f%%, sky %.0f%%)", (System.nanoTime() - t0) / 1000000, b,
                100 * f.scene[Scene.GROUPS.length], Scene.of(f), 100 * Scene.MIN_SHARE, 100 * Scene.MIN_SKY));
        o.line(f("  aesthetic score %.1f of 10 (%s)", f.aesthetic, Aesthetic.words(f.aesthetic)));
    }

    // ------------------------------------------------------------------ rules
    /**
     * Sorts the picture as "Picture category" does, then runs the rules on it, with the same engine and rails as the plan:
     * which rules match, why each other one does not (the first condition that fails, with this picture's value), and the
     * options the plan would get from it. Tags that need the whole phone (duplicates, bursts, blur against your other
     * photos, sent copies) stay unknown here, and a rule that tests them does not match.
     */
    public static Shown rules(Platform pf, Pic p, RuleSet rules, long now, Out o) {
        Shown sh = category(pf, p, now, o);
        FileItem f = sh.file;
        if (f == null) return sh;
        o.line("RULES — " + p.name + " (" + rules.rules.size() + " rules; duplicates, bursts, blur and sent copies need your whole phone, so rules testing them do not match here)");
        Scanner.Result one = new Scanner.Result();
        one.files.add(f);
        Tags.Context ctx = Tags.context(one, new UnitBuilder.Detections());
        Tags.T t = Tags.of(f, ctx, now);
        Estimates est = new Estimates();
        int off = 0, hits = 0;
        StringBuilder notBuilt = new StringBuilder();
        for (Rule r : rules.rules) {
            String who = (r.builtIn ? "built-in" : "your rule") + " \"" + r.name + "\"";
            if (!r.enabled) { if (!r.builtIn) o.line("  - " + who + ": switched off"); else off++; continue; }
            if (r.problem() != null) { o.line("  - " + who + ": not used, " + r.problem()); continue; }
            if (r.matches(t)) {
                hits++;
                sh.matched.add(r.name);
                String rail = r.action == Rule.Action.DELETE && t.idDocument ? "  (but an ID document is never deleted: only an identical extra copy may go)" : "";
                o.line("  ✔ " + who + " MATCHES -> " + r.action.text + (r.onlyIfNoOtherOption ? " (only if no other rule gave an option)" : "") + rail);
                continue;
            }
            List<String> why = new ArrayList<String>();
            if (!r.fileTypeMatches(t))
                why.add("f" + RuleText.appliesTo(r).substring(1) + " — here: " + (t.fileType == null ? "file type not known" : RuleText.fileType(t.fileType)));
            for (Rule.Condition c : r.when) {
                if (r.builtIn && !why.isEmpty()) break;
                if (c.matches(t)) continue;
                Tags.Entry e = t.get(c.tag);
                why.add(RuleText.condition(c) + " — here: " + (e == null ? "no such tag" : e.known ? e.value : "not known"));
                if (r.builtIn) break;                          // built-in rules: the first failing condition is enough
            }
            if (r.builtIn) notBuilt.append("\n    ").append(r.name).append(": ").append(why.isEmpty() ? "no conditions" : why.get(0));
            else {
                o.line("  ✘ " + who + " does not match:");
                for (String w : why) o.line("      " + w);
            }
        }
        if (notBuilt.length() > 0) o.line("  built-in rules that do not match (first failing condition):" + notBuilt);
        if (off > 0) o.line("  " + off + " built-in rule" + (off == 1 ? " is" : "s are") + " switched off");
        Unit u = Unit.forFile(f);
        rules.compile().apply(u, f, t, ctx, est, now);
        sh.options.addAll(u.options);
        o.line("  => " + hits + " rule" + (hits == 1 ? "" : "s") + " match; the plan would get " + (u.options.isEmpty() ? "no option for it (kept)" : u.options.size() + " option" + (u.options.size() == 1 ? "" : "s") + ":"));
        for (Option op : u.options)
            o.line(f("      %s by \"%s\", frees about %.1f MB%s", op.action, op.technique, op.saved / 1e6, op.why == null || op.why.isEmpty() ? "" : " — " + op.why));
        return sh;
    }

    /** Why a soft picture is or is not called shaken (both its focus and its sharpest parts must be soft). */
    static String shakenNote(ImageSignals.S s) {
        if (s.sharp < 0 || s.sharp >= PhotoCategory.SHAKEN) return "";
        if (s.peakSharp >= PhotoCategory.SHAKEN_PEAK)
            return f(" (soft overall, focus %.3f < %.2f, but its sharpest parts are sharp, %.3f >= %.2f: a sharp subject on a blurred background, not shaken)",
                    s.sharp, PhotoCategory.SHAKEN, s.peakSharp, PhotoCategory.SHAKEN_PEAK);
        return f(" (focus %.3f < %.2f and even its sharpest parts are soft, %.3f < %.2f)", s.sharp, PhotoCategory.SHAKEN, s.peakSharp, PhotoCategory.SHAKEN_PEAK);
    }

    /** The page-of-paper measurements on one line (the later ones are not measured when an earlier check already failed). */
    static String pageLine(ImageSignals.S s) {
        if (s.pagePaper < 0) return "  page check: not measured";
        String rest = s.smooth < 0 ? "smooth, ink: not measured (an earlier check failed)"
                : f("smooth %.0f%% of that paper, ink %.1f%% of the picture in %d of 8 bands", 100 * s.smooth, 100 * s.ink, s.inkBands);
        return f("  page check: white level %.0f, plain paper near it %.1f%%, %s", s.whiteLevel, 100 * s.pagePaper, rest);
    }

    /** The tags of this one picture (the blur score and the other whole-scan tags need your whole phone, so they stay unknown here). */
    static void tagLines(FileItem f, long now, Out o) {
        Scanner.Result one = new Scanner.Result();
        one.files.add(f);
        Tags.Context ctx = Tags.context(one, new UnitBuilder.Detections());
        StringBuilder b = new StringBuilder();
        for (Tags.Entry e : Tags.of(f, ctx, now).shown()) b.append(b.length() == 0 ? "" : "; ").append(e.label).append(' ').append(e.value);
        o.line("  tags: " + b);
    }

    static TextRules.Verdict readAndJudge(Platform pf, FileItem f, ImageSignals.S s, double aspect, long now, Out o) {
        int[] d = new int[4];
        int[] px = decode(pf, f.abs, f.size, Sorter.TEXT_EDGE, d, "the picture for reading", o);
        if (px == null) return null;
        long t0 = System.nanoTime();
        TextRules.Words w = pf.readText(f.abs, px, d[2], d[3]);
        long ms = (System.nanoTime() - t0) / 1000000;
        if (w == null) { o.line(f("  ! the text reader gave nothing (%d ms): not available or it failed", ms)); return null; }
        o.line(f("  text reader: %d words in %d ms at %d x %d; %d read confidently", w.text.size(), ms, d[2], d[3], TextRules.goodWords(w)));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < w.text.size(); i++) b.append(w.text.get(i)).append('(').append(w.conf.get(i)).append(") ");
        o.line("  words (confidence): " + b);
        boolean chat = f.area.startsWith("wa_") || "telegram_media".equals(f.area);
        TextRules.Verdict v = TextRules.classify(w, aspect, s.colorful >= 15 && s.flat < 0.5, PhotoCategory.isScreenshot(f), chat, now);
        o.line("  text says: " + (v.kind == null ? "nothing specific" : PhotoCategory.label(v.kind)) + (v.why.isEmpty() ? "" : " — evidence " + v.why));
        return v;
    }

    public static void codes(Platform pf, Pic p, Out o) {
        o.line("QR CODE / BARCODE — " + p.name);
        for (int edge : new int[]{Sorter.EDGE, Sorter.BIG}) {
            Img m = load(pf, p, edge, o);
            if (m == null) continue;
            for (boolean thorough : new boolean[]{false, true}) {
                long t0 = System.nanoTime();
                String[] c = Codes.read(m.l, m.w, m.h, thorough);
                o.line(f("  up to %d px, %s search: %s (%d ms)%s", edge, thorough ? "thorough" : "quick", c == null ? "no code"
                        : c[0] + " \"" + cut(c[1], 120) + "\" -> " + Codes.describe(c[0], c[1]), (System.nanoTime() - t0) / 1000000,
                        edge == Sorter.EDGE ? "   <- the scan uses this size" : ""));
            }
        }
    }

    public static void text(Platform pf, Pic p, long now, Out o) {
        o.line("READ TEXT — " + p.name + " (treated as " + p.area + ")");
        FileItem f = new FileItem("Lab/" + p.name, p.path, p.size, p.mtime);
        f.area = p.area;
        Img m = load(pf, p, Sorter.EDGE, o);
        if (m == null) return;
        ImageSignals.S s = ImageSignals.measure(m.px, m.w, m.h);
        readAndJudge(pf, f, s, m.ow / (double) Math.max(1, m.oh), now, o);
        int[] d = new int[4];
        int[] small = decode(pf, p.path, p.size, Sorter.GREETING_EDGE, d, "the small copy for the greeting check", o);
        if (small != null) {
            TextRules.Words w2 = pf.readText(p.path, small, d[2], d[3]);
            if (w2 != null) o.line("  small copy (" + d[2] + " x " + d[3] + ", the greeting check): " + TextRules.clean(w2));
        }
    }

    /**
     * Mirage (Cactus Compute's vision model) on the picture: what scene it calls it, the objects it names and the text
     * it reads, with its time; then the app's own text reader (Tesseract) on the same copy, for comparison.
     */
    public static void mirage(Platform pf, Pic p, Out o) {
        o.line("MIRAGE: SCENE, OBJECTS, TEXT — " + p.name);
        int[] d = new int[4];
        int[] px = decode(pf, p.path, p.size, Sorter.TEXT_EDGE, d, "the picture", o);
        if (px == null) return;
        long t0 = System.nanoTime();
        String json;
        try { json = pf.mirage(px, d[2], d[3], Mirage.OPTIONS); } catch (Throwable t) { json = null; }
        long ms = (System.nanoTime() - t0) / 1000000;
        if (json == null) {
            String why = pf.mirageNote();
            o.line(f("  ! Mirage gave nothing (%d ms): %s", ms, why == null ? "not available" : why));
        } else {
            o.line(f("  Mirage: %d ms on a %d x %d copy (the first run also loads the 22 MB model)", ms, d[2], d[3]));
            try { for (String l : Mirage.lines(Mirage.read(json))) o.line(l); }
            catch (IllegalArgumentException e) { o.line("  ! could not read Mirage's answer: " + e.getMessage() + ": " + cut(json, 200)); }
        }
        long t1 = System.nanoTime();
        TextRules.Words w = pf.readText(p.path, px, d[2], d[3]);
        long ms2 = (System.nanoTime() - t1) / 1000000;
        if (w == null) o.line(f("  Tesseract (the app's text reader, for comparison): gave nothing (%d ms)", ms2));
        else o.line(f("  Tesseract (the app's text reader, for comparison): %d words in %d ms, %d read confidently: %s", w.text.size(), ms2,
                TextRules.goodWords(w), cut(TextRules.clean(w), 400)));
    }

    /**
     * Would the plan suggest deleting this picture if Mirage read it? Sorts the picture as a scan does today (with
     * Tesseract), then again with Mirage's text (cleaned up: repeats merged, icon fragments dropped) put through the same
     * text rules, plus Mirage's view of the picture (a chat image drawn as a graphic, not a photograph, is a forward);
     * then runs your rules on both and says what the plan would do. Also lists what Mirage saw that no rule uses yet
     * (people, things photographed only to remember them).
     */
    public static Shown mirageVerdict(Platform pf, Pic p, RuleSet rules, long now, Out o) {
        o.line("MIRAGE VERDICT — " + p.name + " (treated as " + p.area + ")");
        Shown sh = new Shown();
        FileItem f = itemFor(p);
        Img m = load(pf, p, Sorter.EDGE, o);
        if (m == null) return sh;
        Sorter.Prep prep = Sorter.measure(pf, f, m.px, new int[]{m.ow, m.oh, m.w, m.h});
        ImageSignals.S s = prep.s;
        boolean read = PhotoCategory.worthReading(f, s);
        boolean chat = f.area.startsWith("wa_") || "telegram_media".equals(f.area);
        boolean photoLike = s.colorful >= 15 && s.flat < 0.5;

        // today: the scan's own text reader
        final List<String> quiet = new ArrayList<String>();
        Out q = new Out() { public void line(String x) { quiet.add(x); } };
        TextRules.Verdict vt = read ? readAndJudge(pf, f, s, prep.aspect, now, q) : null;
        PhotoCategory.Result today = PhotoCategory.classify(f, s, f.code, vt, f.faces);

        // Mirage
        int[] d = new int[4];
        int[] px = decode(pf, p.path, p.size, Sorter.TEXT_EDGE, d, "the picture for Mirage", o);
        String json = null;
        long t0 = System.nanoTime();
        if (px != null) try { json = pf.mirage(px, d[2], d[3], Mirage.OPTIONS); } catch (Throwable t) { json = null; }
        long ms = (System.nanoTime() - t0) / 1000000;
        Mirage.Answer a = null;
        if (json == null) o.line(f("  ! Mirage gave nothing (%d ms): %s", ms, pf.mirageNote() == null ? "not available" : pf.mirageNote()));
        else try { a = Mirage.read(json); } catch (IllegalArgumentException e) { o.line("  ! could not read Mirage's answer: " + e.getMessage()); }

        PhotoCategory.Result withMirage = null;
        FileItem recorded = null;
        if (a != null) {
            AlgorithmV3.Result v3 = AlgorithmV3.sort(f, s, prep.aspect, read, a, now);
            Mirage.Clean c = v3.clean;
            TextRules.Verdict vm = v3.text;
            o.line(f("  Mirage: %d ms on a %d x %d copy; scene: %s", ms, d[2], d[3], a.scene.isEmpty() ? "(nothing said)" : Mirage.join(a.scene, "; ")));
            StringBuilder ob = new StringBuilder();
            for (Mirage.Thing t : a.objects) if (!"text".equals(t.name) && ob.indexOf(t.name) < 0) ob.append(ob.length() == 0 ? "" : ", ").append(t.name);
            o.line("  objects: " + (ob.length() == 0 ? "none named" : ob));
            StringBuilder tb = new StringBuilder();
            for (Mirage.Thing t : c.kept) tb.append(tb.length() == 0 ? "" : " | ").append(t.name);
            o.line(f("  text, %d line%s after clean-up (%d repeat%s merged, %d short fragment%s dropped): %s", c.kept.size(), c.kept.size() == 1 ? "" : "s",
                    c.merged, c.merged == 1 ? "" : "s", c.fragments, c.fragments == 1 ? "" : "s", tb.length() == 0 ? "(none)" : cut(tb.toString(), 400)));
            o.line("  Mirage's text says: " + (vm.kind == null ? "nothing specific" : PhotoCategory.label(vm.kind)) + (vm.why.isEmpty() ? "" : " — evidence " + vm.why)
                    + (vm.date > 0 ? "; date " + Report.day(vm.date) : "") + f(" (%d words read confidently)", vm.goodWords)
                    + (v3.textUsed ? "" : "; not used: a scan does not go by the text of a picture like this (" + (PhotoCategory.isCamera(f) ? "a camera photo" : "nothing recognised") + ")"));
            String ppl = v3.people > 0 ? f("%d %s", v3.people, v3.people == 1 ? "person" : "people") : "no people";
            o.line("  Mirage saw " + (v3.style == null ? ppl : "a " + v3.style + ", " + ppl)
                    + (a.objects.isEmpty() && a.text.isEmpty() ? "; nothing recognised in it" : ""));
            withMirage = v3.category;
            recorded = new FileItem(f.rel, f.abs, f.size, f.mtime);     // what a scan records (the mirage_* tags), copied onto f below
            recorded.area = f.area;
            AlgorithmV3.record(recorded, v3, a);
            o.line("  Mirage tags: kind of picture " + recorded.mirageStyle + "; people " + recorded.miragePeople + "; things "
                    + (recorded.mirageObjects.isEmpty() ? "none" : recorded.mirageObjects) + "; photo taken to remember something " + (recorded.mirageReference ? "yes" : "no")
                    + "; clearly sees something " + (recorded.mirageSees ? "yes" : "no"));
        }

        o.line("  category today (the app's text reader" + (read ? "" : ", not needed here") + "): " + catLine(today));
        if (withMirage != null) o.line("  category with Mirage: " + catLine(withMirage) + (withMirage.category != null && withMirage.category.equals(today.category) ? "  (the same)" : "  <- CHANGED"));

        f.mirageVersion = 0;                                                  // today: the app before Mirage
        List<Option> before = planFor(f, today, rules, now, o, "today");
        sh.v2 = today; sh.v2Options.addAll(before); sh.v3Ms = ms;
        sh.v3Note = a != null ? null : json == null ? (pf.mirageNote() == null ? "Mirage is not available" : pf.mirageNote()) : "Mirage's answer could not be read";
        if (withMirage != null) {
            copyMirage(recorded, f);
            f.v2Category = today.category; f.v2Date = today.date;
            PhotoCategory.settle(f);                                          // as in a scan: the one category from both answers
            if (!withMirage.category.equals(f.category)) {
                PhotoCategory.Result one = new PhotoCategory.Result();
                one.category = f.category; one.date = f.catDate;
                one.why = PhotoCategory.PHOTO.equals(f.category) ? "Mirage says people, but no face was found and it names no man, woman or child" : "a face was found";
                withMirage = one;
                o.line("  settled as: " + catLine(withMirage));
            }
            List<Option> after = planFor(f, withMirage, rules, now, o, "with Mirage");
            sh.v3 = withMirage; sh.v3Options.addAll(after);
            sh.options.addAll(after);
            o.line("  => VERDICT with Mirage: " + verdict(after, withMirage) + (verdict(before, today).equals(verdict(after, withMirage)) ? " (same as today)" : " (today: " + verdict(before, today) + ")"));
        } else {
            sh.options.addAll(before);
            o.line("  => VERDICT today: " + verdict(before, today));
        }
        f.category = withMirage != null ? withMirage.category : today.category;
        sh.file = f;
        return sh;
    }

    /**
     * The trained model (TasteModel) on one picture: measures it as a scan does (sorting, then Mirage, whose tags the
     * model leans on), then shows the model's probability for keep, compress and delete, the rules' suggestion, whether
     * the model would change it in a plan (and if not, why not), and the tags that pushed it most each way. Tags that
     * need your whole phone (duplicates, bursts, blur against your other photos, sent copies) stay unknown here.
     */
    public static Shown trainedModel(Platform pf, Pic p, TasteModel m, RuleSet rules, long now, Out o) {
        o.line("TRAINED MODEL — " + p.name + " (treated as " + p.area + ")");
        Shown sh = new Shown();
        if (m == null) { o.line("  ! no trained model on this phone yet: Settings > Trained model > Check for a new model"); return sh; }
        o.line(f("  model version %d (trained %s, from %d labelled pictures, %d tags); in a plan it changes a suggestion only when at least %.0f%% sure",
                m.version, m.trained, m.examples, m.size(), 100 * m.threshold));
        final List<String> quiet = new ArrayList<String>();
        Shown c = category(pf, p, now, new Out() { public void line(String x) { quiet.add(x); } });
        FileItem f = c.file;
        if (f == null) { for (String x : quiet) o.line(x); return sh; }
        // Mirage, as a scan records it
        int[] d = new int[4];
        int[] px = decode(pf, p.path, p.size, Sorter.TEXT_EDGE, d, "the picture for Mirage", o);
        String json = null;
        long t0 = System.nanoTime();
        if (px != null) try { json = pf.mirage(px, d[2], d[3], Mirage.OPTIONS); } catch (Throwable t) { json = null; }
        long ms = (System.nanoTime() - t0) / 1000000;
        Mirage.Answer a = null;
        if (json != null) try { a = Mirage.read(json); } catch (IllegalArgumentException e) { a = null; }
        if (a != null && f.signals != null) {
            double aspect = f.width > 0 && f.height > 0 ? f.width / (double) f.height : 1;
            AlgorithmV3.record(f, AlgorithmV3.sort(f, f.signals, aspect, PhotoCategory.worthReading(f, f.signals), a, now), a);
            PhotoCategory.settle(f);
            o.line(f("  measured as a scan does: %s; Mirage %d ms (%s, people %d, things: %s)", PhotoCategory.label(f.category), ms, f.mirageStyle,
                    f.miragePeople, f.mirageObjects == null || f.mirageObjects.isEmpty() ? "none" : f.mirageObjects));
        } else o.line("  measured as a scan does: " + PhotoCategory.label(f.category) + "; ! Mirage gave nothing ("
                + (pf.mirageNote() == null ? "not available" : pf.mirageNote()) + "), so its tags are missing and the answer may differ from a scan");
        Scanner.Result one = new Scanner.Result();
        one.files.add(f);
        Tags.Context ctx = Tags.context(one, new UnitBuilder.Detections());
        Tags.T t = Tags.of(f, ctx, now);
        String[] tags = Learner.features(t);
        int known = 0;
        for (String x : m.withOwner(tags)) if (m.weights.containsKey(x)) known++;
        o.line(f("  %d tags, %d of them known to the model", m.withOwner(tags).length, known));

        double[] pr = m.probs(tags);
        o.line(f("  the model says: %s %.0f%%, %s %.0f%%, %s %.0f%%", TasteModel.word(m.labels[0]), 100 * pr[0],
                TasteModel.word(m.labels[1]), 100 * pr[1], TasteModel.word(m.labels[2]), 100 * pr[2]));
        Unit u = Unit.forFile(f);
        rules.compile().apply(u, f, t, ctx, new Estimates(), now);
        sh.options.addAll(u.options);
        Option sug = FinalPlan.suggestion(u);
        String rulesSay = FinalPlan.actionOf(sug);
        o.line("  the rules suggest: " + FinalPlan.actionLabel(rulesSay).toLowerCase(Locale.ROOT) + (sug == null ? " (no rule has anything for it)" : " (\"" + sug.technique + "\")"));
        TasteModel.Says says = m.says(f, tags);
        int best = 0;
        for (int k = 1; k < 3; k++) if (pr[k] > pr[best]) best = k;
        String answer = m.action(best);
        String verdict;
        if (says == null) verdict = "it would not act: it was trained on " + String.join(", ", new java.util.TreeSet<String>(m.places)) + " pictures, not " + f.area;
        else if (answer.equals(rulesSay)) verdict = "it agrees with the rules: nothing changes";
        else if (FinalPlan.DELETE.equals(rulesSay) && !m.spares(says, tags)) verdict = 1 - says.pDelete < m.protectAt()
                ? f("it would leave the rules' delete: %.0f%% sure it is not a delete is below its %.0f%% to spare one", 100 * (1 - says.pDelete), 100 * m.protectAt())
                : "it would leave the rules' delete: it never spares copies (exact duplicates, extra burst shots, sent copies)";
        else if (!FinalPlan.DELETE.equals(rulesSay) && pr[best] < m.threshold) verdict = f("it would leave the rules' suggestion: %.0f%% sure is below its %.0f%%", 100 * pr[best], 100 * m.threshold);
        else if (!FinalPlan.DELETE.equals(rulesSay) && !m.decides(says, tags)) verdict = "it would leave the rules' suggestion: it never deletes pictures with people, favourites or ID documents";
        else if (FinalPlan.COMPRESS.equals(answer) && !hasCompress(u)) verdict = "it would leave the rules' suggestion: no way to compress this file";
        else verdict = "it WOULD CHANGE the suggestion from " + FinalPlan.actionLabel(rulesSay).toLowerCase(Locale.ROOT) + " to "
                + FinalPlan.actionLabel(answer).toLowerCase(Locale.ROOT) + " (labelled \"suggested by the trained model\")";
        o.line("  => in a plan: " + verdict);
        o.line("  pushed toward " + TasteModel.word(m.labels[best]) + ": " + m.pushes(m.withOwner(tags), best, true, 6));
        o.line("  pushed against it: " + m.pushes(m.withOwner(tags), best, false, 4));
        sh.file = f;
        return sh;
    }

    private static boolean hasCompress(Unit u) { for (Option op : u.options) if (FinalPlan.compress(op)) return true; return false; }

    static void copyMirage(FileItem from, FileItem to) {
        to.mirageVersion = from.mirageVersion; to.mirageStyle = from.mirageStyle; to.miragePeople = from.miragePeople; to.mirageObjects = from.mirageObjects; to.mirageScores = from.mirageScores;
        to.mirageScene = from.mirageScene; to.mirageReference = from.mirageReference; to.mirageSees = from.mirageSees; to.v3Category = from.v3Category; to.v3Date = from.v3Date;
    }

    static String catLine(PhotoCategory.Result r) {
        return PhotoCategory.label(r.category) + (r.why == null || r.why.isEmpty() ? "" : " (" + r.why + ")") + (r.date > 0 ? "; date " + Report.day(r.date) : "");
    }

    /** Your rules on the picture with this category: the rules that match and the plan's options, on one or two lines. */
    /** A video picked in the Lab: its path, its name (for the file type) and how to treat it (camera, wa_video, ...). */
    public static FileItem videoItem(String path, String name, long size, long mtime, String area) {
        String n = name.toLowerCase(Locale.ROOT);
        String rel = "camera".equals(area) ? "DCIM/Camera/" + name : "wa_video".equals(area) ? "WhatsApp/Media/WhatsApp Video/" + name
                : "wa_sent_video".equals(area) ? "WhatsApp/Media/WhatsApp Video/Sent/" + name : "download".equals(area) ? "Download/" + name
                : "movies".equals(area) ? "Movies/" + name : "Lab/" + name;
        FileItem f = new FileItem(rel, path, size, mtime);
        f.area = area; f.type = n.endsWith(".mkv") ? "mkv" : "mp4";
        return f;
    }

    /**
     * VIDEO VERDICT: one video through everything a scan does to videos: what the file says (codec, size, frame rate,
     * length), the five frames (VideoCheck), the video tags, which rules match and what the plan would do. phone: the
     * files of the last analysis, or null; they give the camera photos that blur is judged against and the camera
     * videos a sent copy is matched with.
     */
    public static long[] videoVerdict(Platform pf, FileItem f, List<FileItem> phone, RuleSet rules, long now, Out o) {
        o.line("VIDEO VERDICT — " + f.name() + " (treated as " + f.area + ", " + dur(Math.max(0, now - f.mtime)) + " old)");
        boolean read;
        try { read = pf.video(f); } catch (Throwable t) { read = false; }
        if (!read && f.durationMs <= 0) { o.line("  ! Android could not read this video"); return null; }
        o.line(f("  file: %s, %d x %d as shown, %s fps, %.1f s, %.1f Mbps, %s",
                f.vcodec == null ? "codec unknown" : f.vcodec, f.width, f.height, f.fps > 0 ? String.format(Locale.US, "%.1f", f.fps) : "?",
                f.durationMs / 1000.0, f.bitrate / 1e6, Report.size(f.size)));
        long[] used = VideoCheck.look(pf, f, o);

        Scanner.Result one = new Scanner.Result();
        one.now = now;
        one.files.add(f);
        int cams = 0, vids = 0;
        if (phone != null)
            for (FileItem p : phone) {
                if (!"camera".equals(p.area) || p.rel.equals(f.rel)) continue;
                if (p.sharp >= 0) { one.files.add(p); cams++; }
                else if (p.vHashed && Tags.VIDEO.equals(Tags.kind(p))) { one.files.add(p); vids++; }
            }
        o.line(phone == null ? "  (no analysis yet: blur cannot be judged against your photos, and sent copies cannot be matched)"
                : f("  compared with %d camera photos (for blur) and %d fingerprinted camera videos (for sent copies)", cams, vids));
        UnitBuilder.Detections det = new UnitBuilder.Detections();
        VideoCheck.sentCopies(one.files, det.sentCopyOf);
        Tags.Context ctx = Tags.context(one, det);
        Tags.T t = Tags.of(f, ctx, now);
        StringBuilder jw = new StringBuilder();
        int js = VideoCheck.junk(f, ctx.cameraSharp, jw);
        o.line("  junk score: " + (js < 0 ? "not checked" : js + " of 100 (" + jw + "); " + VideoCheck.JUNK + " or more counts as taken by mistake"));
        o.line("  means: " + yes("dark or covered", t.videoDark) + ", " + yes("blurred all through", t.videoBlurry) + ", " + yes("nothing moves", t.videoStill)
                + ", " + yes("silent", t.videoSilent) + ", " + yes("taken by mistake", t.accidentalClip)
                + (det.sentCopyOf.containsKey(f.rel) ? ", WhatsApp copy of " + det.sentCopyOf.get(f.rel) : ""));
        StringBuilder b = new StringBuilder();
        for (Tags.Entry e : t.shown()) if (e.id.startsWith("video") || e.id.endsWith("_video") || e.id.equals(Tags.ACCIDENTAL_CLIP) || e.id.equals(Tags.SENT_COPY)
                || e.id.equals(Tags.AGE_DAYS) || e.id.equals(Tags.AREA)) b.append(b.length() == 0 ? "" : "; ").append(e.label).append(' ').append(e.value);
        o.line("  tags: " + b);
        StringBuilder hit = new StringBuilder();
        for (Rule x : rules.rules) if (x.enabled && x.problem() == null && x.matches(t)) hit.append(hit.length() == 0 ? "" : ", ").append('"').append(x.name).append('"');
        Unit u = Unit.forFile(f);
        rules.compile().apply(u, f, t, ctx, new Estimates(), now);
        StringBuilder ops = new StringBuilder();
        for (Option op : u.options) ops.append(ops.length() == 0 ? "" : "; ").append(op.action).append(" by \"").append(op.technique).append('"')
                .append(op.why == null || op.why.isEmpty() ? "" : " — " + op.why);
        o.line("  rules: " + (hit.length() == 0 ? "none match" : hit + " match"));
        o.line("  plan: " + (ops.length() == 0 ? "no option" : ops));
        o.line("  VERDICT: " + verdict(u.options, new PhotoCategory.Result()));
        return used;
    }

    private static String yes(String what, Boolean b) { return what + (b == null ? " ?" : b ? " YES" : " no"); }

    static List<Option> planFor(FileItem f, PhotoCategory.Result r, RuleSet rules, long now, Out o, String which) {
        f.category = r.category; f.catDate = r.date; f.textPending = false;
        Scanner.Result one = new Scanner.Result();
        one.files.add(f);
        Tags.Context ctx = Tags.context(one, new UnitBuilder.Detections());
        Tags.T t = Tags.of(f, ctx, now);
        StringBuilder hit = new StringBuilder();
        for (Rule x : rules.rules) if (x.enabled && x.problem() == null && x.matches(t)) hit.append(hit.length() == 0 ? "" : ", ").append('"').append(x.name).append('"');
        Unit u = Unit.forFile(f);
        rules.compile().apply(u, f, t, ctx, new Estimates(), now);
        StringBuilder ops = new StringBuilder();
        for (Option op : u.options) ops.append(ops.length() == 0 ? "" : "; ").append(op.action).append(" by \"").append(op.technique).append('"')
                .append(op.why == null || op.why.isEmpty() ? "" : " — " + op.why);
        o.line("  rules " + which + ": " + (hit.length() == 0 ? "none match" : hit + " match") + "; plan: " + (ops.length() == 0 ? "no option (kept)" : ops));
        return u.options;
    }

    static String verdict(List<Option> ops, PhotoCategory.Result r) {
        for (Option op : ops) if ("delete".equals(op.action)) return "SUGGEST DELETING (" + op.technique + ")";
        if (!ops.isEmpty()) return "SUGGEST " + ops.get(0).action.toUpperCase(Locale.ROOT).replace('_', ' ') + " (" + ops.get(0).technique + ")";
        return PhotoCategory.ID.equals(r.category) ? "KEEP (ID document: never deleted)" : "KEEP (no rule gives an option)";
    }

    // ------------------------------------------------------------------ helpers
    static float[] flat(List<float[]> l) {
        float[] o = new float[l.size() * PhotoQuality.FACE_FIELDS];
        for (int i = 0; i < l.size(); i++) System.arraycopy(l.get(i), 0, o, i * PhotoQuality.FACE_FIELDS, PhotoQuality.FACE_FIELDS);
        return o;
    }

    static String cut(String s, int n) { return s.length() <= n ? s : s.substring(0, n - 1) + "…"; }

    static String dur(long ms) {
        if (ms < 60000) return (ms / 1000) + " s";
        if (ms < 3600000) return (ms / 60000) + " min";
        if (ms < 172800000) return (ms / 3600000) + " h";
        return (ms / 86400000) + " days";
    }
}
