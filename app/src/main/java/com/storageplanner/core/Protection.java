package com.storageplanner.core;

import java.util.Iterator;

/**
 * The one check that keeps people, favourites and ID documents from being suggested for deletion. It is code, not a rule:
 * no switch, no edited rule and no rule of yours changes it. {@link RuleSet.Compiled#apply} asks it last for every file, so
 * it holds for every rule; anything else that wants to suggest a delete asks {@link #of} too. Never write a second check.
 */
public final class Protection {
    private Protection() {}

    /** Nothing protects the file. */
    public static final int NONE = 0;
    /** People: only a copy may go, exact, sent, or a worse shot of the same moment (the original or the better one stays). */
    public static final int COPIES_MAY_GO = 1;
    /** An ID document: only an exact copy may go. */
    public static final int EXACT_COPIES_MAY_GO = 2;
    /** A favourite: it is never suggested for deletion, not even as a copy. */
    public static final int NEVER = 3;

    /** How this file is protected; anything but {@link #NONE} is never suggested on its own merits. */
    public static int of(FileItem f) {
        if (Boolean.TRUE.equals(f.favourite)) return NEVER;
        if (PhotoCategory.idDocument(f)) return EXACT_COPIES_MAY_GO;
        if (people(f)) return COPIES_MAY_GO;
        return NONE;
    }

    /**
     * A picture sorted as People, or one Mirage counted people in, whatever it is sorted as; not a drawing or a collage (the
     * same words as the two rules "People" and "People seen by Mirage", which only list this).
     */
    static boolean people(FileItem f) {
        return PhotoCategory.PEOPLE.equals(f.category) || f.mirageVersion > 0 && f.miragePeople >= 1 && Tags.IMAGE.equals(Tags.kind(f)) && f.mirageStyle != null
                && !AlgorithmV3.DRAWN.equals(f.mirageStyle) && !AlgorithmV3.COLLAGE.equals(f.mirageStyle);
    }

    /** Whether a delete for this reason (a Techniques name) may be suggested for the file. */
    public static boolean allows(FileItem f, String technique) {
        switch (of(f)) {
            case NONE: return true;
            case COPIES_MAY_GO: return copy(technique);
            case EXACT_COPIES_MAY_GO: return Techniques.DUPLICATES.equals(technique);
            default: return false;
        }
    }

    /** An identical copy, a sent copy (the original is kept) or a worse shot of a burst: the deletes a "never delete" rule lets through. */
    static boolean copy(String technique) {
        return Techniques.DUPLICATES.equals(technique) || Techniques.SENT.equals(technique) || Techniques.BURSTS.equals(technique);
    }

    /** Takes away the deletes this file must not get. */
    static void apply(Unit u, FileItem f) {
        if (of(f) == NONE) return;
        for (Iterator<Option> it = u.options.iterator(); it.hasNext(); ) {
            Option o = it.next();
            if (o.action.equals("delete") && !allows(f, o.technique)) it.remove();
        }
    }
}
