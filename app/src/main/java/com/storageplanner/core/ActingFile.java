package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * One file in the list you open before "Clean up now": what the clean-up does with it, what that frees and why. Made from
 * the plan ({@link ReviewPlan.Finalization#acting(String)}, the files the page counted and the clean-up takes) or from a
 * clean-up that waits at its question. Pure Java; app/ActingScreen shows them.
 */
public final class ActingFile {
    public final FileItem file;
    /** One of FinalPlan.TYPES. */
    public final String type;
    /** FinalPlan.DELETE or COMPRESS. */
    public final String action;
    /** What it frees: the file's size, or for one made smaller the (expected) difference. */
    public final long frees;
    public final String why;
    /** The size of its smaller copy when that is made already; 0: none. */
    public final long copy;

    private ActingFile(FileItem file, String type, String action, long frees, String why, long copy) {
        this.file = file; this.type = type; this.action = action; this.frees = frees; this.why = why == null ? "" : why; this.copy = copy;
    }

    public static ActingFile of(FinalPlan.Entry e) { return new ActingFile(e.file, e.type, e.action, e.saved(), Piles.why(e), 0); }

    /** why: null for its reason in the plan, else why it stays. */
    public static ActingFile of(Cleanup.Item it, String why) {
        FileItem f = it.file();
        return new ActingFile(f, Tags.kind(f), it.action, it.smaller() ? it.size - it.copySize : it.size, why == null ? it.why : why, it.smaller() ? it.copySize : 0);
    }

    public boolean smaller() { return FinalPlan.COMPRESS.equals(action); }

    public static long frees(Collection<ActingFile> l) { long b = 0; for (ActingFile f : l) b += f.frees; return b; }

    /** By type, in the order of the plan, and in each what frees most first; the same files always stand in the same order. */
    public static List<ActingFile> listed(Collection<ActingFile> files) {
        List<ActingFile> l = new ArrayList<ActingFile>(files);
        Collections.sort(l, new Comparator<ActingFile>() {
            public int compare(ActingFile x, ActingFile y) {
                int a = at(x.type), b = at(y.type);
                if (a != b) return a < b ? -1 : 1;
                if (x.frees != y.frees) return x.frees > y.frees ? -1 : 1;
                return x.file.rel.compareTo(y.file.rel);
            }
        });
        return l;
    }

    private static int at(String type) {
        for (int i = 0; i < FinalPlan.TYPES.length; i++) if (FinalPlan.TYPES[i].equals(type)) return i;
        return FinalPlan.TYPES.length;
    }
}
