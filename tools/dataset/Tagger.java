package com.storageplanner.test;

import com.storageplanner.core.*;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.storageplanner.core.Scanner;
import javax.imageio.ImageIO;

/**
 * Dataset tagger (tools/dataset, not part of the app): puts the downloaded pictures of one batch on a virtual phone and
 * runs the app's own analysis on it (Scanner, Sorter, UnitBuilder, FinalPlan, Tags, Learner.features), so each picture
 * gets the tags the phone would give it and the rules' suggestion.
 *
 * The phone folder is guessed from the file name (Drive has no phone folders): IMG-...-WA... = WhatsApp images,
 * Screenshot... = screenshots, IMG_/PXL_ = camera, anything else = Pictures. The file date is the earlier of Drive's
 * created and modified times (the app reads the photo's own EXIF date itself). Pixels, text and Mirage come from the
 * sidecars prep.py wrote: the upright picture, the Tesseract page's words and Mirage's answer.
 *
 * usage: Tagger <work dir> <batch csv> <out jsonl> [now ms]
 * One JSON line per picture: file_id, place, file_type, size_kb, rules_action, rules_reason, tags (id=value list).
 */
public final class Tagger {

    /** The desktop platform with each picture's sidecars standing in for the phone's decoder, text reader and Mirage. */
    static final class DatasetPlatform extends JvmPlatform {
        final Map<String, String> base = new HashMap<String, String>();      // virtual phone path -> work/<file_id>
        final Map<int[], String> decoded = Collections.synchronizedMap(new IdentityHashMap<int[], String>());
        final long fixedNow;

        DatasetPlatform(String dev, long now) { super(dev); this.fixedNow = now; }

        @Override public long now() { return fixedNow; }

        int[] size(String path) {
            try {
                String js = new String(Files.readAllBytes(new File(base.get(path) + ".prep.json").toPath()), StandardCharsets.UTF_8);
                Matcher w = Pattern.compile("\"w\":\\s*(\\d+)").matcher(js), h = Pattern.compile("\"h\":\\s*(\\d+)").matcher(js);
                return w.find() && h.find() ? new int[] {Integer.parseInt(w.group(1)), Integer.parseInt(h.group(1))} : null;
            } catch (Exception e) { return null; }
        }

        @Override public int[] argb(String path, int longEdge, int[] dims) {
            String b = base.get(path);
            int[] wh = size(path);
            if (b == null || wh == null) return null;
            try {
                BufferedImage im = ImageIO.read(new File(b + ".view.jpg"));
                if (im == null) return null;
                double s = Math.min(1.0, (double) longEdge / Math.max(wh[0], wh[1]));
                int w = Math.max(1, (int) Math.round(wh[0] * s)), h = Math.max(1, (int) Math.round(wh[1] * s));
                BufferedImage sc = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = sc.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(im, 0, 0, w, h, null); g.dispose();
                dims[0] = wh[0]; dims[1] = wh[1]; dims[2] = w; dims[3] = h;
                int[] px = sc.getRGB(0, 0, w, h, null, 0, w);
                decoded.put(px, path);
                return px;
            } catch (Exception e) { return null; }
        }

        @Override public int[] luma(String path, int[] dims) {
            int[] px = argb(path, 1024, dims);
            if (px == null) return null;
            decoded.remove(px);
            int[] l = new int[px.length];
            for (int i = 0; i < px.length; i++) {
                int p = px[i];
                l[i] = (299 * ((p >> 16) & 255) + 587 * ((p >> 8) & 255) + 114 * (p & 255)) / 1000;
            }
            return l;
        }

        @Override public boolean imageSize(String path, int[] dims) {
            int[] wh = size(path);
            if (wh == null) return false;
            dims[0] = wh[0]; dims[1] = wh[1];
            return true;
        }

        @Override public TextRules.Words readText(String path, int[] argb, int w, int h) {
            File side = new File(base.get(path) + ".ocr.json");
            if (base.get(path) == null || !side.exists()) return null;
            try { return CategoryTest.words(new String(Files.readAllBytes(side.toPath()), StandardCharsets.UTF_8)); } catch (Exception e) { return null; }
        }

        @Override public String mirage(int[] argb, int w, int h, String options) {
            String path = decoded.remove(argb);
            if (path == null || base.get(path) == null) return null;
            File side = new File(base.get(path) + ".mirage.json");
            try { return side.exists() ? new String(Files.readAllBytes(side.toPath()), StandardCharsets.UTF_8) : null; } catch (Exception e) { return null; }
        }

        @Override public String mirageNote() { return null; }
        @Override public String prepareMirage(Scanner.Progress pr) { return null; }
    }

    /** The phone folder for a file name (see the class comment). */
    static String folder(String name) {
        if (name.matches("(?i)IMG-\\d{8}-WA\\d+.*")) return "WhatsApp/Media/WhatsApp Images";
        if (name.toLowerCase(Locale.ROOT).startsWith("screenshot")) return "Pictures/Screenshots";
        if (name.matches("(?i)(IMG|PXL)_.*")) return "DCIM/Camera";
        return "Pictures";
    }

    static List<String[]> csv(File f) throws Exception {
        List<String[]> rows = new ArrayList<String[]>();
        String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        List<String> row = new ArrayList<String>();
        StringBuilder cell = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (q) {
                if (c == '"' && i + 1 < s.length() && s.charAt(i + 1) == '"') { cell.append('"'); i++; }
                else if (c == '"') q = false;
                else cell.append(c);
            } else if (c == '"') q = true;
            else if (c == ',') { row.add(cell.toString()); cell.setLength(0); }
            else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < s.length() && s.charAt(i + 1) == '\n') i++;
                row.add(cell.toString()); cell.setLength(0);
                if (!(row.size() == 1 && row.get(0).isEmpty())) rows.add(row.toArray(new String[0]));
                row = new ArrayList<String>();
            } else cell.append(c);
        }
        if (cell.length() > 0 || !row.isEmpty()) { row.add(cell.toString()); rows.add(row.toArray(new String[0])); }
        return rows;
    }

    static long time(String iso) {
        try { return iso == null || iso.isEmpty() ? 0 : Instant.parse(iso).toEpochMilli(); } catch (Exception e) { return 0; }
    }

    static String js(String s) {
        if (s == null) return "null";
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 0x20) b.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
            else b.append(c);
        }
        return b.append('"').toString();
    }

    public static void main(String[] a) throws Exception {
        File work = new File(a[0]);
        long now = a.length > 3 ? Long.parseLong(a[3]) : System.currentTimeMillis();
        List<String[]> rows = csv(new File(a[1]));
        String[] head = rows.remove(0);
        Map<String, Integer> col = new HashMap<String, Integer>();
        for (int i = 0; i < head.length; i++) col.put(head[i].trim(), i);

        File dev = Files.createTempDirectory("dataset-phone").toFile();
        new File(dev, "meta").mkdirs();
        Files.write(new File(dev, "meta/usagestats.json").toPath(), "{}".getBytes(StandardCharsets.UTF_8));
        File sd = new File(dev, "sdcard");
        DatasetPlatform pf = new DatasetPlatform(dev.getPath(), now);
        Map<String, String> idOf = new LinkedHashMap<String, String>();      // rel -> file_id
        Set<String> used = new HashSet<String>();
        int missing = 0;
        for (String[] r : rows) {
            String id = r[col.get("file_id")], name = r[col.get("file_name")];
            File orig = null;
            File[] cands = work.listFiles();
            if (cands != null) for (File c : cands) {
                String n = c.getName();
                if (n.startsWith(id + ".") && !n.endsWith(".view.jpg") && !n.endsWith(".json")) orig = c;
            }
            if (orig == null) { missing++; System.err.println("not downloaded: " + id); continue; }
            String rel = folder(name) + "/" + name;
            for (int k = 2; !used.add(rel); k++) {            // two pictures with the same name: keep both
                int dot = name.lastIndexOf('.');
                rel = folder(name) + "/" + (dot > 0 ? name.substring(0, dot) + " (" + k + ")" + name.substring(dot) : name + " (" + k + ")");
            }
            File dst = new File(sd, rel);
            dst.getParentFile().mkdirs();
            Files.copy(orig.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING);
            long c = time(r[col.get("created_time")]), m = time(r[col.get("modified_time")]);
            long when = c > 0 && m > 0 ? Math.min(c, m) : Math.max(c, m);
            if (when > 0) dst.setLastModified(Math.min(when, now));
            pf.base.put(dst.getAbsolutePath(), new File(work, id).getPath());
            idOf.put(rel, id);
        }

        Scanner.Progress quiet = new Scanner.Progress() { public void update(String s, int d, int t) {} public boolean cancelled() { return false; } };
        Scanner.Options opt = new Scanner.Options();
        opt.mirageBudgetMs = 60 * 60 * 1000L;
        Scanner.Result res = Scanner.scan(pf, quiet, opt);
        UnitBuilder ub = new UnitBuilder(res, new Estimates(), 34, RuleSet.defaults());
        Map<String, Unit> units = new HashMap<String, Unit>();
        for (Unit u : ub.units) units.put(u.id, u);
        Map<String, TrainSet.Row> out = TrainSet.rows(res, units, Tags.context(res, ub.det));

        int n = 0;
        try (PrintWriter w = new PrintWriter(new File(a[2]), "UTF-8")) {
            for (FileItem f : res.files) {
                String id = idOf.get(f.rel);
                TrainSet.Row row = out.get(f.rel);
                if (id == null) continue;
                StringBuilder b = new StringBuilder("{\"file_id\":").append(js(id)).append(",\"place\":").append(js(f.area))
                        .append(",\"file_type\":").append(js(f.type)).append(",\"size_kb\":").append(f.size / 1000);
                if (row == null) b.append(",\"error\":\"not analysed\"");
                else {
                    b.append(",\"rules_action\":").append(js(row.rules)).append(",\"rules_reason\":").append(js(row.reason)).append(",\"tags\":[");
                    for (int i = 0; i < row.tags.length; i++) b.append(i > 0 ? "," : "").append(js(row.tags[i]));
                    b.append(']');
                }
                w.println(b.append('}'));
                n++;
            }
        }
        deleteAll(dev);
        System.out.println("tagger: " + n + " pictures tagged" + (missing > 0 ? ", " + missing + " not downloaded" : "")
                + (res.mirageNote != null ? " (Mirage: " + res.mirageNote + ")" : ""));
    }

    static void deleteAll(File f) {
        File[] k = f.listFiles();
        if (k != null) for (File c : k) deleteAll(c);
        f.delete();
    }
}
