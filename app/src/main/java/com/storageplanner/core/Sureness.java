package com.storageplanner.core;

/**
 * How sure a suggestion to delete is: every delete rule belongs to one of three groups, and what it suggests is in that
 * group. The app ships a group for each built-in rule and starts your own rules in the last one; only you move a rule to
 * another group (nothing moves on its own). Files made smaller and files kept have none.
 */
public final class Sureness {
    private Sureness() {}

    /** Nothing is lost: a copy stays, or there is nothing in it. */
    public static final String SURE = "sure";
    /** Past its date: a code, a payment, a ticket. */
    public static final String CERTAIN = "certain";
    /** A matter of taste: look at each one. */
    public static final String JUDGE = "judge";

    /** The groups, the most sure first. */
    public static final String[] ALL = {SURE, CERTAIN, JUDGE};

    public static boolean known(String group) { return SURE.equals(group) || CERTAIN.equals(group) || JUDGE.equals(group); }

    public static String label(String group) {
        return SURE.equals(group) ? "100% sure" : CERTAIN.equals(group) ? "Most certain" : JUDGE.equals(group) ? "Your judgement" : "Make smaller or keep";
    }

    /** What the group means, in a few words. */
    public static String hint(String group) {
        return SURE.equals(group) ? "nothing is lost" : CERTAIN.equals(group) ? "past its date" : JUDGE.equals(group) ? "worth a look at each one" : "nothing is deleted";
    }

    /** 0 for the most sure; 3 without a group. */
    public static int order(String group) {
        for (int i = 0; i < ALL.length; i++) if (ALL[i].equals(group)) return i;
        return ALL.length;
    }

    /**
     * The group of a file of the plan, by what is suggested for it, so it stays the same whatever you choose. A delete that
     * comes from no rule (the trained model's, or one you picked) is for your judgement. Null: to make smaller, or nothing.
     */
    public static String of(FinalPlan.Entry e) {
        if (FinalPlan.DELETE.equals(e.suggestedAction)) return e.suggested.group == null ? JUDGE : e.suggested.group;
        if (FinalPlan.COMPRESS.equals(e.suggestedAction)) return null;
        return FinalPlan.DELETE.equals(e.action) || ReviewPlan.planned(e) ? JUDGE : null;
    }
}
