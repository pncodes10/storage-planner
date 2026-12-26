package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.TimeZone;

/**
 * How much smaller pictures get, measured on some of the user's own before the first plan is made: which pictures, for
 * how long, and what comes out. A picture counts for what a clean-up would save on it, so one that a clean-up leaves as it
 * is counts as nothing saved. The result is a share of the bytes, not the middle of the pictures: when half of them get
 * much smaller and half not at all, the middle says nothing about the sum. Pure Java; the app (Calibrator) makes the copies.
 */
public final class Savings {
    private Savings() {}

    /** At most this many of a kind (PHOTO, CHAT, SCREENSHOT), and this long. Time one kind leaves goes to the next. */
    static final int[] MOST = {24, 24, 12};
    static final long[] MS = {60000, 15000, 15000};
    /** This many are measured (or all there are), however long it takes: fewer say too little. */
    public static final int LEAST = 8;
    /** Files opened in one stretch of the list to find one the rules would make smaller. */
    static final int TRIES = 20;

    /** What a phone does with one picture. */
    public interface Look {
        /** {width, height} in pixels, from the start of the file; null when it can't be read. */
        int[] size(FileItem f);
        /** Bytes of the copy a clean-up would make; the file's own size when it would leave it as it is; -1 when that can't be said (left out). */
        long copy(FileItem f, Estimates.Kind k);
        long millis();
    }

    /** What came out for one kind. */
    public static final class Result {
        public final Estimates.Kind kind;
        public int n;
        public long looked, saved, ms;
        Result(Estimates.Kind k) { kind = k; }

        /** One picture: a copy that is not at least 10 % smaller isn't kept, so it saves nothing. */
        void add(long size, long copy) {
            n++; looked += size;
            if (copy <= size * (1 - Estimates.MIN_SAVING)) saved += size - copy;
        }
        public double share() { return looked <= 0 ? 0 : saved / (double) looked; }
    }

    /**
     * Measures every kind est has no number for yet and puts what it finds there; one that is stopped half way stays as it
     * was, so the next analysis that carries on measures it. Returns what was measured.
     */
    public static List<Result> measure(List<FileItem> files, Estimates est, Look look, Scanner.Progress pr) {
        List<Result> out = new ArrayList<Result>();
        long left = 0;
        for (Estimates.Kind k : Estimates.Kind.values()) {
            if (est.measured(k) > 0) continue;
            left += MS[k.ordinal()];
            Result r = one(files, k, left, look, pr);
            if (r == null) return out;                                           // stopped
            left = Math.max(0, left - r.ms);
            if (r.n == 0) continue;
            est.measured(k, r.share(), r.n);
            out.add(r);
        }
        return out;
    }

    private static Result one(List<FileItem> files, Estimates.Kind k, long limit, Look look, Scanner.Progress pr) {
        Result r = new Result(k);
        List<List<FileItem>> spread = spread(files, k);
        long t0 = look.millis();
        int failed = 0;
        String stage = "Measuring how much smaller your " + k.many + " get";
        for (int i = 0; i < spread.size(); i++) {
            if (pr.cancelled()) return null;
            if (r.n >= LEAST && look.millis() - t0 >= limit) break;
            pr.update(stage, i + 1, spread.size());
            List<FileItem> stretch = spread.get(i);
            for (int j = 0; j < stretch.size() && j < TRIES; j++) {
                long took = look.millis() - t0;
                if (took >= limit && r.n >= LEAST) break;
                if (took >= 3 * limit) { r.n = 0; r.ms = took; return r; }          // it hardly gets anywhere: no number is better than one from a few
                FileItem f = stretch.get(j);
                if (!smallerByRule(f, k, look.size(f))) continue;
                long c = look.copy(f, k);
                if (c >= 0) { r.add(f.size, c); break; }
                failed++;
                if (pr.cancelled()) return null;
            }
        }
        if (failed > 0 && r.n < LEAST) r.n = 0;                                      // the same: too many could not be measured
        r.ms = look.millis() - t0;
        return r;
    }

    // ------------------------------------------------------------------ which pictures
    /** Whether the built-in rules would make pictures of this type and place smaller, as far as the list of files tells. */
    static boolean of(FileItem f, Estimates.Kind k) {
        if (f.type == null || f.area == null || f.size <= 0) return false;
        switch (k) {
            case PHOTO: return f.type.equals("jpeg") && (f.area.equals("camera") || f.area.equals("pictures"));
            case CHAT: return f.type.equals("jpeg") && (f.area.equals("wa_image") || f.area.equals("wa_sent"));
            default: return f.type.equals("png") && f.area.equals("screenshot");
        }
    }

    /** The rest of those rules: a photo that is already compressed hard for its size in pixels is left alone. */
    static boolean smallerByRule(FileItem f, Estimates.Kind k, int[] size) {
        if (size == null || size[0] <= 0 || size[1] <= 0) return false;
        double bpp = f.size * 8.0 / ((double) size[0] * size[1]);
        return k == Estimates.Kind.SCREENSHOT || bpp >= (k == Estimates.Kind.PHOTO ? 1.0 : 0.5);
    }

    /**
     * The pictures of a kind in equal stretches of one list, by year and by size within a year (up in one year, down in the
     * next, so that no step through the list keeps hitting the same size): one is taken from each, so years and sizes count
     * as often as they are on the phone. The stretches come in an order that jumps over the whole
     * list, so stopping early leaves an even spread too; in each, the middle one first.
     */
    static List<List<FileItem>> spread(List<FileItem> files, Estimates.Kind k) {
        final List<FileItem> l = new ArrayList<FileItem>();
        for (FileItem f : files) if (of(f, k)) l.add(f);
        final java.util.Map<FileItem, Integer> year = new java.util.IdentityHashMap<FileItem, Integer>();
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        java.util.TreeSet<Integer> years = new java.util.TreeSet<Integer>();
        for (FileItem f : l) { c.setTimeInMillis(f.mtime); year.put(f, c.get(Calendar.YEAR)); years.add(c.get(Calendar.YEAR)); }
        final List<Integer> order = new ArrayList<Integer>(years);
        Collections.sort(l, new Comparator<FileItem>() {
            public int compare(FileItem a, FileItem b) {
                int y = year.get(a) - year.get(b);
                boolean down = order.indexOf(year.get(a)) % 2 == 1;
                return y != 0 ? y : a.size != b.size ? (a.size < b.size != down ? -1 : 1) : a.rel.compareTo(b.rel);
            }
        });
        int n = Math.min(MOST[k.ordinal()], l.size());
        List<List<FileItem>> out = new ArrayList<List<FileItem>>();
        for (int i : jumping(n)) {
            int from = (int) ((long) i * l.size() / n), to = (int) ((long) (i + 1) * l.size() / n), mid = (from + to) / 2;
            List<FileItem> s = new ArrayList<FileItem>(l.subList(mid, to));
            s.addAll(l.subList(from, mid));
            out.add(s);
        }
        return out;
    }

    /** 0 .. n-1, each next one far from those before: a counter's bits read backwards give 0, 1/2, 1/4, 3/4, 1/8 ... of the way. */
    static List<Integer> jumping(int n) {
        java.util.Set<Integer> out = new java.util.LinkedHashSet<Integer>();
        for (long i = 0; out.size() < n; i++) out.add((int) ((Integer.reverse((int) i) & 0xffffffffL) * n >>> 32));
        return new ArrayList<Integer>(out);
    }
}
