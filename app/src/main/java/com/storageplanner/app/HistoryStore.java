package com.storageplanner.app;

import android.content.Context;
import android.util.AtomicFile;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * What Clean up did to each file, kept on the phone: removed (to the Recycle bin) or made smaller (the smaller copy saved
 * next to it as NAME_sp.ext, the original to the bin), when, and why. Searched by file name from the History screen, so a
 * file found in the Recycle bin can be looked up. One line per file in history.tsv; main thread only.
 */
final class HistoryStore {
    private HistoryStore() {}

    /** removed: moved to the bin as part of the plan; smaller: a smaller copy was made and the original moved to the bin;
     *  copy: a smaller copy was made but the original is still there (you said no to Android, or it was stopped). */
    static final String REMOVED = "removed", SMALLER = "smaller", COPY = "copy", BACK = "back",
            /** Reviewed and kept (or it cannot be made smaller): nothing was changed, and the plan does not suggest it again. */
            KEPT = "kept";

    static final class Record {
        long time;              // when Clean up did it
        String run;             // which clean-up (its start time), for "See what changed"
        String status;          // REMOVED, SMALLER, COPY, BACK, KEPT
        String name;            // the original's file name
        String path;            // where the original was
        long size;
        String copy;            // the smaller copy's path (SMALLER, COPY)
        long copySize;
        String why;             // the plan's reason, in words
        String pile;            // the pile title it was in
        String binPath;         // where the original sits in the bin (".trashed-..." next to it), when found

        boolean hasCopy() { return copy != null && !copy.isEmpty(); }
        long freed() { return SMALLER.equals(status) ? Math.max(0, size - copySize) : REMOVED.equals(status) ? size : 0; }
    }

    private static final String FILE = "history.tsv";
    private static List<Record> all;

    /** Every record, newest first. */
    static List<Record> all(Context c) {
        if (all == null) all = read(new File(c.getFilesDir(), FILE));
        return all;
    }

    /** What one clean-up changed, in the order it was done (not the files it left as they are). */
    static List<Record> ofRun(Context c, String run) {
        List<Record> out = new ArrayList<Record>();
        for (Record r : all(c)) if (run.equals(r.run) && !KEPT.equals(r.status)) out.add(r);
        Collections.reverse(out);
        return out;
    }

    /** Records whose file name (or the smaller copy's) contains what you typed; a Recycle bin name (".trashed-1712345678-IMG_1.jpg") works too. */
    static List<Record> search(Context c, String q) {
        String s = clean(q);
        List<Record> out = new ArrayList<Record>();
        for (Record r : all(c)) {
            if (s.isEmpty() || clean(r.name).contains(s) || r.copy != null && clean(new File(r.copy).getName()).contains(s)) out.add(r);
        }
        return out;
    }

    /** Lower case, without a bin prefix (".trashed-<time>-") and surrounding spaces or quotes. */
    static String clean(String q) {
        if (q == null) return "";
        String s = q.trim().toLowerCase(Locale.ROOT);
        int slash = s.lastIndexOf('/');
        if (slash >= 0) s = s.substring(slash + 1);
        s = s.replaceAll("^[\"']+|[\"']+$", "");
        s = s.replaceFirst("^\\.?trashed-\\d+-", "");
        return s.trim();
    }

    /** The newest record of this file, with this smaller copy if it has one; null when there is none. */
    static Record find(Context c, String path, String copy) {
        for (Record r : all(c)) if (r.path.equals(path) && (copy.isEmpty() || copy.equals(r.copy))) return r;
        return null;
    }

    static void add(Context c, Record r) {
        all(c).add(0, r);
        save(c);
    }

    static void save(Context c) {
        final List<Record> copy = new ArrayList<Record>(all(c));
        final File f = new File(c.getFilesDir(), FILE);
        Saver.run(new Runnable() { public void run() { write(f, copy); } });
    }

    // ------------------------------------------------------------------ file
    private static String esc(String s) { return s == null ? "" : s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n"); }

    private static String unesc(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\\' && i + 1 < s.length()) { char n = s.charAt(++i); b.append(n == 't' ? '\t' : n == 'n' ? '\n' : n); }
            else b.append(ch);
        }
        return b.toString();
    }

    private static List<Record> read(File f) {
        List<Record> l = new ArrayList<Record>();
        BufferedReader in = null;
        try {
            in = new BufferedReader(new InputStreamReader(new AtomicFile(f).openRead(), StandardCharsets.UTF_8));
            String line;
            while ((line = in.readLine()) != null) {
                String[] p = line.split("\t", -1);
                if (p.length < 12) continue;
                try {
                    Record r = new Record();
                    r.time = Long.parseLong(p[0]); r.run = unesc(p[1]); r.status = unesc(p[2]); r.name = unesc(p[3]); r.path = unesc(p[4]);
                    r.size = Long.parseLong(p[5]); r.copy = unesc(p[6]); r.copySize = Long.parseLong(p[7]); r.why = unesc(p[8]);
                    r.pile = unesc(p[9]); r.binPath = unesc(p[10]);
                    l.add(r);
                } catch (NumberFormatException ignored) {}
            }
        } catch (Throwable ignored) {
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
        return l;
    }

    private static synchronized void write(File f, List<Record> l) {
        AtomicFile af = new AtomicFile(f);
        FileOutputStream out = null;
        try {
            out = af.startWrite();
            StringBuilder b = new StringBuilder();
            for (Record r : l)
                b.append(r.time).append('\t').append(esc(r.run)).append('\t').append(esc(r.status)).append('\t').append(esc(r.name)).append('\t')
                 .append(esc(r.path)).append('\t').append(r.size).append('\t').append(esc(r.copy)).append('\t').append(r.copySize).append('\t')
                 .append(esc(r.why)).append('\t').append(esc(r.pile)).append('\t').append(esc(r.binPath)).append('\t').append('\n');
            out.write(b.toString().getBytes(StandardCharsets.UTF_8));
            af.finishWrite(out);
        } catch (Throwable t) {
            if (out != null) af.failWrite(out);
        }
    }
}
