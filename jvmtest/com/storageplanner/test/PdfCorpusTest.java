package com.storageplanner.test;

import com.storageplanner.core.*;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Runs the PDF classifier (PdfCheck.judge, then PdfCheck.decide with the built-in rules) on a corpus of invented PDFs and
 * compares it with what each one is. Not part of CI: the corpus is built outside the repository.
 *
 *   python3 tools/pdf_corpus/make_corpus.py OUT     the PDFs and OUT/manifest.tsv (expected kind, date, actions)
 *   python3 tools/pdf_corpus/run_ocr.py OUT         page 1 drawn at 1600 px and read by the app's tesseract.js page
 *   java -cp CLASSES com.storageplanner.test.PdfCorpusTest OUT [--strict]
 *
 * Prints a table per PDF (expected and actual kind, what decided it, the plan's action for each age and area) and the
 * accuracy per kind; writes OUT/results.tsv. Exits non-zero on a mismatch only with --strict.
 */
public final class PdfCorpusTest {
    static final long DAY = 86400000L;
    static final double[] AGES = {2, 40, 120, 400};
    static final String[] AREAS = {"download", "document", "wa_doc"};

    static final class Case {
        String id, file, kind, date, group, note;
        List<String> accept;
        Map<String, String> actions = new LinkedHashMap<String, String>();   // "area:age" -> expected action
    }

    static String rel(String area, String name) {
        return "download".equals(area) ? "Download/" + name : "document".equals(area) ? "Documents/" + name : "WhatsApp/Media/WhatsApp Documents/" + name;
    }

    static String day(long ms) {
        if (ms <= 0) return "-";
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date(ms));
    }

    /** The group of rules a kind falls under: what matters for the plan. */
    static String group(String kind) {
        if (kind == null) return "document";
        switch (kind) {
            case PhotoCategory.PAYMENT: case PhotoCategory.RECEIPT: case PhotoCategory.BILL: return "money";
            case PhotoCategory.ID: case PdfCheck.IMPORTANT: case PdfCheck.UNREAD: return "protected";
            case PdfCheck.READING: return PhotoCategory.DOCUMENT;           // reading material is plain material (only large ones are removed)
            default: return kind;
        }
    }

    static String pad(String s, int n) {
        if (s == null) s = "-";
        if (s.length() > n) return s.substring(0, n - 1) + "~";
        StringBuilder b = new StringBuilder(s);
        while (b.length() < n) b.append(' ');
        return b.toString();
    }

    public static void main(String[] a) throws Exception {
        if (a.length < 1) { System.out.println("usage: PdfCorpusTest <corpus dir> [--strict]"); System.exit(2); }
        File dir = new File(a[0]);
        boolean strict = Arrays.asList(a).contains("--strict");
        long now = 0;
        List<Case> cases = new ArrayList<Case>();
        for (String l : Files.readAllLines(new File(dir, "manifest.tsv").toPath(), StandardCharsets.UTF_8)) {
            if (l.startsWith("# now=")) { now = Long.parseLong(l.substring(6).trim()); continue; }
            if (l.startsWith("#") || l.trim().isEmpty()) continue;
            String[] p = l.split("\t", -1);
            Case c = new Case();
            c.id = p[0]; c.file = p[1]; c.kind = p[2]; c.accept = Arrays.asList(p[3].split(",")); c.date = p[4]; c.group = p[5]; c.note = p[7];
            for (String s : p[6].split(",")) { String[] kv = s.split("="); c.actions.put(kv[0], kv[1]); }
            cases.add(c);
        }
        Map<String, String[]> pages = new HashMap<String, String[]>();
        for (String l : Files.readAllLines(new File(dir, "pages.tsv").toPath(), StandardCharsets.UTF_8)) {
            if (l.startsWith("#")) continue;
            String[] p = l.split("\t", -1);
            pages.put(p[0], p);
        }

        int kindOk = 0, groupOk = 0, actOk = 0, actAll = 0, dangerous = 0;
        Map<String, int[]> perKind = new LinkedHashMap<String, int[]>();
        List<String> mismatches = new ArrayList<String>();
        PrintWriter out = new PrintWriter(new File(dir, "results.tsv"), "UTF-8");
        out.println("id\tfile\tgroup\texpected\tactual\tok\tname_says\ttext_says\tread\tgood_words\tdate_expected\tdate_read\tdecided_by\taction_mismatches\tremoved_important");
        System.out.println(pad("case", 22) + " " + pad("expected", 9) + " " + pad("actual", 9) + " ok  " + pad("name", 9) + " " + pad("text", 9)
                + " " + pad("date exp/read", 23) + " " + pad("actions d/D/W @2,40,120,400", 32) + " decided by");
        for (Case c : cases) {
            String[] pg = pages.get(c.id);
            boolean read = pg != null && "READ".equals(pg[1]);
            TextRules.Words p1 = null, grey = null, p2 = null;
            double aspect = 0.71;
            if (read) {
                p1 = words(dir, c.id, "");
                String[] wh = pg[2].split("x");
                aspect = Integer.parseInt(wh[0]) / (double) Integer.parseInt(wh[1]);
                // what the phone reads after page 1 (PdfCheck.read): greyscale when page 1 gives few words, page 2 when still nearly empty
                if (PdfCheck.needsGrey(p1)) grey = words(dir, c.id, ".grey");
                int pagesN = pg.length > 6 && !pg[6].isEmpty() ? Integer.parseInt(pg[6]) : 1;
                if (pagesN > 1 && PdfCheck.needsPage2(PdfCheck.chosen(p1, grey, null))) p2 = words(dir, c.id, ".p2");
            }
            TextRules.Words w = read ? PdfCheck.chosen(p1, grey, p2) : null;
            String extra = (grey != null ? " +grey" : "") + (p2 != null ? " +page2" : "");
            String byName = PdfCheck.fromName(c.file);
            TextRules.Verdict v = PdfCheck.judgeRead(c.file, read, p1, grey, p2, aspect, now);
            TextRules.Verdict textOnly = w == null ? null : PdfCheck.judgeRead("x.pdf", true, p1, grey, p2, aspect, now);   // a name that says nothing
            String textKind = textOnly == null ? "(unread)" : textOnly.kind;
            int good = w == null ? 0 : TextRules.goodWords(w);

            String decided;
            if (w == null) decided = (PdfCheck.UNREAD.equals(v.kind) ? "not opened: kept (" : "name only (page not drawn: ") + (pg == null ? "?" : pg[5]) + ")";
            else if (!eq(v.kind, textKind)) decided = "name over text (text said " + textKind + ")";
            else if (v.why.contains("the file name")) decided = "name (text said nothing specific; " + good + " good words)";
            else decided = "text" + extra + ": " + (v.why.isEmpty() ? good + " good words" : v.why);

            boolean ok = c.accept.contains(v.kind);
            boolean gok = group(c.kind).equals(group(v.kind)) || ok;
            if (ok) kindOk++;
            if (gok) groupOk++;
            int[] pk = perKind.get(c.kind);
            if (pk == null) perKind.put(c.kind, pk = new int[3]);
            pk[0]++; if (ok) pk[1]++; if (gok) pk[2]++;

            // the plan, for each area and age
            StringBuilder acts = new StringBuilder();
            List<String> bad = new ArrayList<String>();
            boolean removedImportant = false;
            for (String area : AREAS) {
                if (acts.length() > 0) acts.append(' ');
                for (double age : AGES) {
                    FileItem f = new FileItem(rel(area, c.file), "/sd/" + rel(area, c.file), 2000000, now - (long) (age * DAY));
                    f.area = area; f.type = "pdf"; f.category = v.kind; f.catDate = v.date; f.pdfVersion = PdfCheck.VERSION;
                    PdfCheck.Decision dcs = PdfCheck.decide(f, RuleSet.defaults(), now);
                    String act = FinalPlan.DELETE.equals(dcs.action) ? "DELETE" : FinalPlan.KEEP.equals(dcs.action) ? "KEEP" : dcs.action.toUpperCase(Locale.ROOT);
                    String key = area + ":" + (int) age, exp = c.actions.get(key);
                    acts.append(act.charAt(0));
                    actAll++;
                    if (act.equals(exp)) actOk++;
                    else {
                        bad.add(key + " " + act + " (want " + exp + ")");
                        if ("protected".equals(group(c.kind)) && "DELETE".equals(act)) removedImportant = true;
                    }
                }
            }
            if (removedImportant) dangerous++;
            String dateCol = (c.date.equals("-") ? "-" : c.date) + "/" + day(v.date);
            System.out.println(pad(c.id, 22) + " " + pad(c.kind, 9) + " " + pad(v.kind, 9) + " " + (ok ? "ok " : gok ? "~  " : "NO ") + " "
                    + pad(byName, 9) + " " + pad(textKind, 9) + " " + pad(dateCol, 23) + " " + pad(acts.toString() + (bad.isEmpty() ? "" : " x" + bad.size()), 32)
                    + " " + decided + (removedImportant ? "  ** IMPORTANT PAPER REMOVED **" : ""));
            if (!ok || !bad.isEmpty()) mismatches.add(c.id + ": " + c.kind + " -> " + v.kind + (bad.isEmpty() ? "" : "; " + bad));
            out.println(String.join("\t", c.id, c.file, c.group, c.kind, String.valueOf(v.kind), ok ? "ok" : gok ? "group" : "no", String.valueOf(byName),
                    String.valueOf(textKind), read ? "yes" : "no", String.valueOf(good), c.date, day(v.date), decided, String.join("; ", bad),
                    removedImportant ? "yes" : ""));
        }
        out.close();

        System.out.println();
        System.out.println("Actions column: D=DELETE K=KEEP, for download / document / wa_doc, each at ages 2, 40, 120, 400 days (2 MB file).");
        System.out.println();
        System.out.println(pad("kind", 10) + " cases  kind ok  rule group ok");
        for (Map.Entry<String, int[]> e : perKind.entrySet()) {
            int[] k = e.getValue();
            System.out.println(pad(e.getKey(), 10) + String.format(Locale.US, " %5d  %3d (%3.0f%%)  %3d (%3.0f%%)", k[0], k[1], 100.0 * k[1] / k[0], k[2], 100.0 * k[2] / k[0]));
        }
        int n = cases.size();
        System.out.println(String.format(Locale.US, "overall    %5d  %3d (%3.0f%%)  %3d (%3.0f%%)", n, kindOk, 100.0 * kindOk / n, groupOk, 100.0 * groupOk / n));
        System.out.println(String.format(Locale.US, "plan actions right: %d/%d (%.0f%%); PDFs where an important paper would be removed: %d",
                actOk, actAll, 100.0 * actOk / actAll, dangerous));
        System.out.println("PdfCorpusTest: " + (n - mismatches.size()) + "/" + n + " PDFs fully as expected; results in " + new File(dir, "results.tsv"));
        if (strict && !mismatches.isEmpty()) {
            for (String m : mismatches) System.out.println("MISMATCH " + m);
            System.exit(1);
        }
    }

    static TextRules.Words words(File dir, String id, String suffix) throws Exception {
        File f = new File(dir, "ocr/" + id + suffix + ".json");
        return f.isFile() ? TextRules.parseJson(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)) : null;
    }

    static boolean eq(String x, String y) { return x == null ? y == null : x.equals(y); }
}
