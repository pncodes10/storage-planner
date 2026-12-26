package com.storageplanner.core;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What you have reviewed: for each file (by path) and each installed app (by unit id) the action that was on screen when
 * you looked at it or chose it. A mark counts only for that action: when a rule, the model or a new version turns a file
 * into a delete later, it has to be looked at again. A file's mark also holds its size and date, so another file with
 * the same name starts unreviewed, and for a delete the pile it was shown in: a file you saw as "a copy, the other one
 * stays" needs a new look when it becomes "an old meme". Pure Java; the app keeps it in marks.tsv.
 */
public final class ReviewMarks {
    private static final class Mark {
        final String action, pile; final long size, mtime;
        boolean open;                                    // you decided this file on purpose, not by scrolling past it
        Mark(String action, String pile, long size, long mtime) { this.action = action; this.pile = pile; this.size = size; this.mtime = mtime; }
        Mark copy() { Mark m = new Mark(action, pile, size, mtime); m.open = open; return m; }
        boolean same(Mark o) { return o != null && action.equals(o.action) && pile.equals(o.pile) && size == o.size && mtime == o.mtime; }
    }

    private final Map<String, Mark> by = new LinkedHashMap<String, Mark>();
    /** The marks of 4.6.1 were taken over, or there was no plan left to read them against: they are not looked at again. */
    public boolean oldTaken;

    public int size() { return by.size(); }

    // ------------------------------------------------------------------ files
    private static Mark of(FinalPlan.Entry e) {
        String pile = FinalPlan.DELETE.equals(e.action) ? Piles.of(e) : null;
        return new Mark(e.action, pile == null ? "" : pile, e.file.size, e.file.mtime);
    }

    /** You saw this file with its action (or set that action); true when that is new. */
    public boolean mark(FinalPlan.Entry e) { return put(e.file.rel, of(e)); }

    /** You decided on this file on purpose (a swipe, a tap, a button), changed or not; true when that is new. */
    public boolean decide(FinalPlan.Entry e) {
        boolean added = mark(e);
        Mark m = by.get(e.file.rel);
        if (m == null || m.open || !of(e).same(m)) return added;
        return m.open = true;
    }

    /** Whether you decided on this file on purpose, with the action it has now. */
    public boolean decided(FinalPlan.Entry e) { return counts(e) && by.get(e.file.rel).open; }

    /** Whether you reviewed this file as it is planned now. */
    public boolean counts(FinalPlan.Entry e) { return of(e).same(by.get(e.file.rel)); }

    // ------------------------------------------------------------------ installed apps and their caches
    private static Mark of(Option o) { return new Mark(o == null ? FinalPlan.KEEP : o.action, "", 0, 0); }

    /** You saw this app (or its cache) with this suggestion; null: it is kept. */
    public boolean mark(Unit u, Option o) { return put(u.id, of(o)); }

    public boolean counts(Unit u, Option o) { return of(o).same(by.get(u.id)); }

    // ------------------------------------------------------------------ changes
    private boolean put(String id, Mark m) {
        if (id.indexOf('\t') >= 0 || id.indexOf('\n') >= 0 || m.same(by.get(id))) return false;
        by.put(id, m);
        return true;
    }

    public void remove(Collection<String> ids) { for (String i : ids) by.remove(i); }

    /** Start over: nothing is reviewed any more (also not what an older version marked). */
    public void clear() { by.clear(); oldTaken = true; }

    /** These ids' marks, to put back with {@link #restore}. */
    public ReviewMarks some(Collection<String> ids) {
        ReviewMarks out = new ReviewMarks();
        for (String i : ids) if (by.containsKey(i)) out.by.put(i, by.get(i).copy());
        return out;
    }

    /** Puts these ids back to what {@link #some} held (no mark there: none here). */
    public void restore(Collection<String> ids, ReviewMarks before) {
        for (String i : ids) { Mark m = before.by.get(i); if (m == null) by.remove(i); else by.put(i, m); }
    }

    /**
     * Takes over the marks of 4.6.1, once: they held a file's pile and path, not what was going to happen to it. So none
     * counts for a delete. One in the "make smaller" pile counts where the plan still makes the file smaller, and any mark
     * counts on a file you chose to keep. seen, reviewed: the old files' lines (paths; pile TAB path). Returns how many
     * files count as reviewed no longer because the plan deletes them.
     */
    public int takeOld(List<FinalPlan.Entry> plan, Set<String> seen, Set<String> reviewed) {
        oldTaken = true;
        int again = 0;
        for (FinalPlan.Entry e : plan) {
            if (!ReviewPlan.planned(e) || by.containsKey(e.file.rel)) continue;
            String key = Piles.reviewKey(e);
            boolean marked = seen.contains(e.file.rel) || key != null && reviewed.contains(key);
            if (FinalPlan.DELETE.equals(e.action)) { if (marked || e.chosen) again++; }
            else if (FinalPlan.COMPRESS.equals(e.action)) { if (reviewed.contains(Piles.SMALLER + "\t" + e.file.rel)) mark(e); }
            else if (e.chosen && marked) mark(e);
        }
        return again;
    }

    // ------------------------------------------------------------------ text: a first line, then "action pile size date id" a line, and for one decided on
    // purpose a second with only the id (the other four empty or 0), which builds before 4.7 skip
    private static final String HEAD = "marks 1", OLD = " old-taken", OPEN = "\t\t0\t0\t";

    public String toText() {
        StringBuilder b = new StringBuilder(HEAD).append(oldTaken ? OLD : "").append('\n');
        for (Map.Entry<String, Mark> e : by.entrySet()) {
            Mark m = e.getValue();
            b.append(m.action).append('\t').append(m.pile).append('\t').append(m.size).append('\t').append(m.mtime).append('\t').append(e.getKey()).append('\n');
            if (m.open) b.append(OPEN).append(e.getKey()).append('\n');
        }
        return b.toString();
    }

    /** Reads what toText wrote; a line that cannot be read is left out (the file is then not reviewed). */
    public static ReviewMarks fromText(String s) {
        ReviewMarks out = new ReviewMarks();
        if (s == null) return out;
        String[] lines = s.split("\n");
        out.oldTaken = lines[0].equals(HEAD + OLD);
        for (int i = 1; i < lines.length; i++) {
            String[] p = lines[i].split("\t", 5);
            if (lines[i].startsWith(OPEN)) { Mark m = out.by.get(lines[i].substring(OPEN.length())); if (m != null) m.open = true; continue; }
            if (p.length != 5 || p[0].isEmpty() || p[4].isEmpty()) continue;
            try { out.by.put(p[4], new Mark(p[0], p[1], Long.parseLong(p[2]), Long.parseLong(p[3]))); } catch (NumberFormatException ignored) {}
        }
        return out;
    }
}
