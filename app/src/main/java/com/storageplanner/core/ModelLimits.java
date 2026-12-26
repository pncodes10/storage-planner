package com.storageplanner.core;

/**
 * What the trained model may not do to a suggestion, however sure it is. Release builds always have all three (ALL, a
 * constant: no setting is read); debug builds can switch them off one by one to see what the model would do.
 */
public final class ModelLimits {
    /** Never make a delete out of a file the rules do not suggest deleting. */
    public final boolean noAddedDelete;
    /** Never delete people, favourites and ID documents, as {@link Protection} says (matters only when noAddedDelete is off). */
    public final boolean noProtectedDelete;
    /** Never spare a copy the rules delete (exact duplicate, extra burst shot, sent copy): its original stays. */
    public final boolean noSparedCopy;

    public ModelLimits(boolean noAddedDelete, boolean noProtectedDelete, boolean noSparedCopy) {
        this.noAddedDelete = noAddedDelete; this.noProtectedDelete = noProtectedDelete; this.noSparedCopy = noSparedCopy;
    }

    public static final ModelLimits ALL = new ModelLimits(true, true, true);

    /**
     * The action the model gives this entry, or null to leave the suggestion: only when it is over TasteModel.SURE sure.
     * A delete it is sure is not one is made smaller when it can be, else kept. It never changes keep into make smaller or
     * back: its answers do not tell those apart.
     */
    public String action(FinalPlan.Entry e, TasteModel.Says s) {
        if (s == null || !s.sure() || e.unit != null && e.unit.smallCopyOf != null) return null;          // a clean-up's smaller copy goes by its original
        boolean suggested = FinalPlan.DELETE.equals(e.suggestedAction);
        if (s.delete() == suggested) return null;
        if (suggested) return noSparedCopy && s.copy ? null : FinalPlan.possible(e, FinalPlan.COMPRESS) ? FinalPlan.COMPRESS : FinalPlan.KEEP;
        return noAddedDelete || noProtectedDelete && Protection.of(e.file) != Protection.NONE ? null : FinalPlan.DELETE;
    }
}
