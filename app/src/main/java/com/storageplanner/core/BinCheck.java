package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The last check before a file goes to the Recycle bin, asked again right before every move:
 * - the file is there, with the size and date the plan was made with;
 * - a file that goes because it is a copy leaves another copy behind: one that is on the phone, unchanged, and does not
 *   go in the same clean-up. That is worked out for the whole clean-up first, so it does not depend on the order; a file
 *   that goes for a reason of its own (an old meme that is also the best copy) needs none;
 * - the original of a smaller copy: the copy is there, whole. That copy itself never goes in the same clean-up, whatever the
 *   plan says about it: it takes the original's place;
 * - an installer that goes because its app is installed: the app still is.
 * Anything else stays where it is, with the reason. Pure Java.
 */
public final class BinCheck {
    /** What is on the phone. */
    public interface Phone {
        /** {size, date} of a file, null when it is not there. */
        long[] stat(String abs);
        /** Whether this app is installed now. */
        boolean installed(String pkg);
    }

    /** One file that is to go. */
    public static final class Item {
        final FileItem file;
        /** Set for a file made smaller: its new copy, which stays. */
        final String copy; final long copySize;
        /** The copies one of which has to stay; null when the file needs none. */
        final List<FileItem> stayers;
        final int rank;
        /** Set for an installer that goes because this app is installed. */
        final String app;

        /** A file to remove; stayers: from {@link Copies#stayers}. */
        public Item(FileItem f, List<FileItem> stayers) { this(f, stayers, null, 0, 0, null); }
        /** The original of a smaller copy. */
        public Item(FileItem f, String copy, long copySize) { this(f, null, copy, copySize, 0, null); }
        private Item(FileItem f, List<FileItem> stayers, String copy, long copySize, int rank, String app) {
            file = f; this.stayers = stayers; this.copy = copy; this.copySize = copySize; this.rank = rank; this.app = app;
        }
        /** The file's full path. */
        public String path() { return file.abs; }
        /** The item for a file the plan deletes. */
        public static Item of(FinalPlan.Entry e, Copies copies) {
            boolean installed = e.option != null && Techniques.INSTALLED_APK.equals(e.option.technique);
            return new Item(e.file, copies.stayers(e), null, 0, BinCheck.rank(e), installed ? e.file.apkPackage : null);
        }
    }

    public static final String GONE = "no longer on the phone", CHANGED = "changed since the analysis",
            NO_COPY = "no other copy would have stayed", NO_SMALLER = "the smaller copy is missing",
            IS_SMALLER = "it is the smaller copy that takes the original's place", NO_APP = "the app is no longer installed";

    private final Phone phone;
    private final Map<String, Item> items = new HashMap<String, Item>();       // by full path: what goes
    private final Set<String> smaller = new HashSet<String>();                 // the smaller copies that take an original's place: they stay
    private final Set<String> held = new HashSet<String>();                    // copies that would have been the last one

    public BinCheck(Collection<Item> all, Phone phone) {
        this.phone = phone;
        List<Item> need = new ArrayList<Item>();
        for (Item i : all) { items.put(i.file.abs, i); if (i.stayers != null) need.add(i); if (i.copy != null) smaller.add(i.copy); }
        // copies first, the ones you chose yourself last: the file held back is then the one closest to the original
        Collections.sort(need, new Comparator<Item>() {
            public int compare(Item x, Item y) { return x.rank != y.rank ? x.rank - y.rank : x.file.rel.compareTo(y.file.rel); }
        });
        for (Item i : need) if (!someStays(i)) held.add(i.file.abs);
    }

    private boolean someStays(Item i) {
        for (FileItem s : i.stayers) if (stays(s)) return true;
        return false;
    }

    /** Whether this copy is on the phone after the clean-up: it does not go, or its smaller copy takes its place. */
    private boolean stays(FileItem s) {
        Item i = smaller.contains(s.abs) ? null : items.get(s.abs);
        if (i != null && i.copy != null) return i.copySize > 0 && size(i.copy) == i.copySize;
        if (i != null && !held.contains(s.abs)) return false;
        return unchanged(s) == null;
    }

    private long size(String abs) { long[] s = phone.stat(abs); return s == null ? -1 : s[0]; }

    private String unchanged(FileItem f) {
        long[] s = phone.stat(f.abs);
        return s == null ? GONE : s[0] != f.size || Math.abs(s[1] - f.mtime) > Settled.SAME_MS ? CHANGED : null;
    }

    /** Why this file must not go now, or null when it may. A file this clean-up does not know never goes. */
    public String refuse(String abs) {
        Item i = items.get(abs);
        if (i == null) return "not part of this clean-up";
        String why = unchanged(i.file);
        if (why != null) return why;
        if (smaller.contains(abs)) return IS_SMALLER;
        if (i.copy != null) return i.copySize > 0 && size(i.copy) == i.copySize ? null : NO_SMALLER;
        if (i.app != null && !phone.installed(i.app)) return NO_APP;
        if (i.stayers != null && (held.contains(abs) || !someStays(i))) return NO_COPY;
        return null;
    }

    // ------------------------------------------------------------------ which copies can stand in for a file
    /** Copies first (0), then shots, then sent copies, then what you chose yourself. */
    public static int rank(FinalPlan.Entry e) {
        String r = e.option == null ? "" : e.option.technique;
        return e.chosen ? 3 : Techniques.DUPLICATES.equals(r) ? 0 : Techniques.BURSTS.equals(r) ? 1 : 2;
    }

    /** The copies of the last analysis, looked up by file. */
    public static final class Copies {
        private final UnitBuilder.Detections det;
        private final Map<String, FileItem> files;
        private final Map<String, List<String>> links = new HashMap<String, List<String>>(),      // both ways, any kind
                same = new HashMap<String, List<String>>(), shots = new HashMap<String, List<String>>(), installers = new HashMap<String, List<String>>();   // by the kept file

        public Copies(UnitBuilder.Detections det, Map<String, FileItem> files) {
            this.det = det; this.files = files;
            for (Map.Entry<String, String> l : det.duplicateOf.entrySet()) { put(same, l.getValue(), l.getKey()); link(l); }
            for (Map.Entry<String, String> l : det.burstExtraOf.entrySet()) { put(shots, l.getValue(), l.getKey()); link(l); }
            for (Map.Entry<String, String> l : det.sentCopyOf.entrySet()) link(l);
            for (Map.Entry<String, String> l : det.installerExtraOf.entrySet()) put(installers, l.getValue(), l.getKey());     // not linked: they are not copies
        }

        private void link(Map.Entry<String, String> l) { put(links, l.getKey(), l.getValue()); put(links, l.getValue(), l.getKey()); }

        private static void put(Map<String, List<String>> m, String k, String v) {
            List<String> l = m.get(k);
            if (l == null) { l = new ArrayList<String>(); m.put(k, l); }
            l.add(v);
        }

        /**
         * The copies one of which has to stay when this file is deleted; null when it needs none. By the reason it goes
         * for: an exact copy needs an identical file, a sent copy its original (or a file identical to it), a worse shot
         * the better one or another shot of that moment, an extra installer another installer of its app (one you set to
         * delete yourself needs none: they are not copies). A copy you set to delete yourself needs any other copy. A file
         * that goes for a reason of its own needs none, and neither does the installer of an app that is installed. An empty list: nothing can stand in, so the file stays.
         */
        public List<FileItem> stayers(FinalPlan.Entry e) {
            String rel = e.file.rel, reason = e.option == null ? "" : e.option.technique, k = null;
            Set<String> out = new LinkedHashSet<String>();
            if (Techniques.INSTALLED_APK.equals(reason)) return null;
            boolean dup = Techniques.DUPLICATES.equals(reason), sent = Techniques.SENT.equals(reason), shot = Techniques.BURSTS.equals(reason);
            if (e.chosen) {
                if (!links.containsKey(rel)) { if (!dup && !sent && !shot) return null; }
                else group(rel, out);
            } else if (dup) { if ((k = det.duplicateOf.get(rel)) != null) { same(k, out); if (det.installerExtraOf.containsKey(k)) same(det.installerExtraOf.get(k), out); } }
            else if (Techniques.INSTALLER_EXTRAS.equals(reason)) {
                if ((k = det.installerExtraOf.get(rel)) != null) { same(k, out); for (String x : list(installers, k)) same(x, out); }
            }
            else if (sent) { if ((k = det.sentCopyOf.get(rel)) != null) same(k, out); }
            else if (shot) { if ((k = det.burstExtraOf.get(rel)) != null) { same(k, out); out.addAll(list(shots, k)); } }
            else return null;
            out.remove(rel);
            List<FileItem> l = new ArrayList<FileItem>();
            for (String r : out) { FileItem f = files.get(r); if (f != null) l.add(f); }
            return l;
        }

        private static List<String> list(Map<String, List<String>> m, String k) { List<String> l = m.get(k); return l == null ? Collections.<String>emptyList() : l; }

        /** k and every file identical to it. */
        private void same(String k, Set<String> out) {
            String first = det.duplicateOf.get(k);
            if (first == null) first = k;
            out.add(k); out.add(first); out.addAll(list(same, first));
        }

        /** Every file linked to this one as a copy, directly or through another. */
        private void group(String rel, Set<String> out) {
            List<String> open = new ArrayList<String>();
            open.add(rel); out.add(rel);
            while (!open.isEmpty()) for (String n : list(links, open.remove(open.size() - 1))) if (out.add(n)) open.add(n);
        }
    }
}
