package com.storageplanner.app;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

import com.storageplanner.core.CopyChoice;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.PhotoQuality;
import com.storageplanner.core.Report;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Copies of one photo or one moment: the file the algorithm keeps (best) and every file flagged because of it
 * (exact duplicates, near-identical burst shots, WhatsApp Sent copies). The user ticks which ones to delete; at least
 * one always stays.
 */
final class Group {
    static final int DUPLICATE = 1, BURST = 2, SENT = 3;

    final FileItem best;
    final List<FileItem> members = new ArrayList<FileItem>();      // best first, then the one asked about, then the rest
    private final Map<String, Integer> kind = new HashMap<String, Integer>();

    private Group(FileItem best, FileItem focus) {
        this.best = best;
        members.add(best);
        List<String> copies = Session.copiesOf.get(best.rel);
        List<FileItem> rest = new ArrayList<FileItem>();
        if (copies != null)
            for (String r : copies) {
                FileItem f = Session.fileByRel.get(r);
                if (f == null || kind.containsKey(r)) continue;
                kind.put(r, relationOf(f));
                if (f != focus) rest.add(f);
            }
        if (focus != null && focus != best && kind.containsKey(focus.rel)) members.add(focus);
        Collections.sort(rest, new Comparator<FileItem>() {                    // better shots first, then by name
            public int compare(FileItem x, FileItem y) {
                double sx = x.quality != null ? x.quality.sharp : x.sharp, sy = y.quality != null ? y.quality.sharp : y.sharp;
                if (sx != sy) return Double.compare(sy, sx);
                return x.rel.compareTo(y.rel);
            }
        });
        members.addAll(rest);
        kind.put(best.rel, dominant());
    }

    /** The group of a file, whether it is the kept one or a flagged copy; null if it has no copies. */
    static Group of(FileItem f) {
        if (f == null || Session.ub == null) return null;
        String k = keeperRel(f);
        FileItem best = k != null ? Session.fileByRel.get(k) : Session.copiesOf.containsKey(f.rel) ? f : null;
        if (best == null) return null;
        Group g = new Group(best, f);
        return g.members.size() >= 2 ? g : null;
    }

    private static String keeperRel(FileItem f) {
        String k = Session.ub.det.duplicateOf.get(f.rel);
        if (k == null) k = Session.ub.det.burstExtraOf.get(f.rel);
        if (k == null) k = Session.ub.det.sentCopyOf.get(f.rel);
        return k;
    }

    private static int relationOf(FileItem f) {
        if (Session.ub.det.duplicateOf.containsKey(f.rel)) return DUPLICATE;
        if (Session.ub.det.burstExtraOf.containsKey(f.rel)) return BURST;
        return SENT;
    }

    private int dominant() {
        boolean b = false, d = false;
        for (Map.Entry<String, Integer> e : kind.entrySet()) { if (e.getValue() == BURST) b = true; if (e.getValue() == DUPLICATE) d = true; }
        return b ? BURST : d ? DUPLICATE : SENT;
    }

    int kindOf(FileItem m) { Integer k = kind.get(m.rel); return k == null ? dominant() : k; }
    String key() { return best.rel; }
    boolean isBurst() { return dominant() == BURST; }

    /** One line for the whole group. */
    String relation() {
        boolean same = true; int k0 = -1;
        for (FileItem m : members) if (m != best) { int k = kindOf(m); if (k0 < 0) k0 = k; else if (k != k0) same = false; }
        if (!same) return "Copies of the same photo";
        switch (k0) {
            case DUPLICATE: return "Identical copies (byte for byte)";
            case BURST: return members.size() == 2 ? "Two shots of the same moment" : members.size() + " shots of the same moment";
            default: return "WhatsApp copy of a camera photo";
        }
    }

    /** Short facts under one photo: how it relates, then what the photo-quality check found. */
    String note(FileItem m) {
        int k = kindOf(m);
        if (k == DUPLICATE) return m == best ? "Original place" : "Identical copy";
        if (k == SENT) return m == best ? "Full-quality original" : "WhatsApp's compressed copy";
        List<String> bits = new ArrayList<String>();
        if (m == best) bits.add("★ Best shot");
        String eyes = PhotoQuality.eyesLabel(m.quality);
        if (eyes != null && m.quality.faces > 0) bits.add(eyes);
        if (isTop(m, 0)) bits.add("Sharpest");
        if (isTop(m, 1)) bits.add("Best light");
        StringBuilder b = new StringBuilder();
        for (String s : bits) b.append(b.length() == 0 ? "" : " · ").append(s);
        return b.length() == 0 ? "Similar shot" : b.toString();
    }

    /** Whether m is clearly the best of the group on focus (what 0) or exposure (what 1). */
    private boolean isTop(FileItem m, int what) {
        if (m.quality == null || members.size() < 2) return false;
        double mine = what == 0 ? m.quality.sharp : m.quality.exposure(), second = -1;
        for (FileItem o : members) {
            if (o == m) continue;
            if (o.quality == null) return false;
            double v = what == 0 ? o.quality.sharp : o.quality.exposure();
            if (v >= mine) return false;
            second = Math.max(second, v);
        }
        return what == 0 ? mine > 1.15 * second : mine - second > 0.05;
    }

    /** Why the algorithm keeps `best` rather than `other`. */
    List<String> whyBest(FileItem other) {
        List<String> r = new ArrayList<String>();
        int k = kindOf(other);
        if (k == DUPLICATE) { r.add("Same file; this copy is in " + folder(best)); return r; }
        if (k == SENT) { r.add("Full-quality original; the other is WhatsApp's smaller copy"); return r; }
        if (best.quality != null && other.quality != null) r.addAll(PhotoQuality.reasons(best.quality, other.quality));
        else if (best.sharp > other.sharp) r.add("Sharper");
        if (r.isEmpty()) r.add("Practically the same shot");
        return r;
    }

    private List<String> paths() {
        List<String> l = new ArrayList<String>();
        for (FileItem m : members) l.add(m.rel);
        return l;
    }

    /** What is ticked now: the copies the plan deletes. */
    Set<String> current(Context c) {
        Set<String> s = new HashSet<String>();
        for (FileItem m : members) {
            FinalPlan.Entry e = PlanStore.entry(c, m.rel);
            if (e != null && FinalPlan.DELETE.equals(e.action)) s.add(m.rel);
        }
        return s;
    }

    /** Whether at least one copy stays with these ticks. */
    boolean allowed(Set<String> delete) { return CopyChoice.allowed(paths(), delete); }

    /** What the plan does with each copy today (path -> action). */
    Map<String, String> now(Context c) {
        Map<String, String> now = new HashMap<String, String>();
        for (FileItem m : members) {
            FinalPlan.Entry e = PlanStore.entry(c, m.rel);
            if (e != null) now.put(m.rel, e.action);
        }
        return now;
    }

    /** Puts your ticks into the plan (core/CopyChoice) and marks the copies reviewed: you looked at them side by side. */
    void apply(Context c, Set<String> delete) {
        Map<String, String> now = now(c);
        List<FinalPlan.Entry> all = new ArrayList<FinalPlan.Entry>();
        for (FileItem m : members) {
            FinalPlan.Entry e = PlanStore.entry(c, m.rel);
            if (e != null) all.add(e);
        }
        Map<String, String> set = CopyChoice.actions(paths(), best.rel, delete, now);
        for (String action : new String[]{FinalPlan.DELETE, FinalPlan.KEEP}) {
            List<FinalPlan.Entry> l = new ArrayList<FinalPlan.Entry>();
            for (FinalPlan.Entry e : all) if (action.equals(set.get(e.file.rel))) l.add(e);
            if (!l.isEmpty()) PlanStore.set(c, l, action);
        }
        Reviews.decide(c, all);
    }

    /** Summary of a selection, for buttons and TalkBack. */
    String summary(Set<String> delete, Map<String, String> now) { return CopyChoice.summary(paths(), delete, now); }

    static String facts(FileItem f) {
        StringBuilder b = new StringBuilder();
        if (f.width > 0 && f.height > 0) b.append(f.width).append('×').append(f.height).append(" · ");
        b.append(Report.size(f.size)).append(" · ").append(Ui.date(f.mtime));
        return b.toString();
    }

    static String folder(FileItem f) {
        int s = f.rel.lastIndexOf('/');
        return s < 0 ? "Internal storage" : f.rel.substring(0, s);
    }

    /** Delete / Smaller / Keep badge (the standard action icons). Fixed colours: it always sits on the dark photo background. */
    static TextView badge(Context c, float sp) {
        TextView t = Ui.text(c, "", sp, 0xFFFFFFFF, true);
        t.setPadding(Ui.dp(c, 9), Ui.dp(c, 3), Ui.dp(c, 9), Ui.dp(c, 3));
        t.setGravity(Gravity.CENTER);
        t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return t;
    }

    /** action: what happens to the copy (core/CopyChoice.after). */
    static void setBadge(Context c, TextView t, String action) {
        Ui.actionBadgeText(c, t, action, FinalPlan.DELETE.equals(action) ? "Delete" : FinalPlan.COMPRESS.equals(action) ? "Smaller" : "Keep");
    }

    /** Spoken description of one member and its current state. */
    String spoken(FileItem m, String action) {
        return (FinalPlan.DELETE.equals(action) ? "Marked for deletion: " : FinalPlan.COMPRESS.equals(action) ? "Will be made smaller: " : "Kept: ") + m.name() + ". " + note(m).replace("★ ", "") + ". "
                + facts(m).replace(" · ", ", ") + ".";
    }
}
