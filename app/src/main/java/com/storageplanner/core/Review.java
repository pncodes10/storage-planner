package com.storageplanner.core;

/** The options a decision on a unit names: an approval is kept as the technique of the option it approved. */
public final class Review {
    private Review() {}

    /**
     * Prefix of an approved technique the user picked for a file the rules would keep (see Unit.userDelete). Written by
     * versions up to 4.6.1; read, so those decisions still count (FinalPlan.build).
     */
    public static final String CHOSEN = "chosen:";

    public static Option optionFor(Unit u, String technique) {
        if (technique == null) return null;
        if (technique.startsWith(CHOSEN)) return u.userDelete(technique.substring(CHOSEN.length()));
        for (Option o : u.options) if (o.technique.equals(technique)) return o;
        return null;
    }

    /** The unit's delete option, if any (a file has at most one). */
    public static Option deleteOption(Unit u) {
        for (Option o : u.options) if (o.action.equals("delete")) return o;
        return null;
    }
}
