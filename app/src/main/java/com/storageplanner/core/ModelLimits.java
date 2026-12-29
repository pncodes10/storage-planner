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

    /** How sure it must be of a delete the rules do not suggest (matters only when noAddedDelete is off); sparing a file always asks for TasteModel.SURE. */
    public final double addOver;

    /** The strengths of its delete suggestions, as the owner chose them: over 95, 90 and 85 % sure. */
    public static final String[] STRENGTHS = {"Soft", "Mild", "Aggressive"};
    public static final double[] ADD_OVER = {0.95, 0.90, 0.85};

    public ModelLimits(boolean noAddedDelete, boolean noProtectedDelete, boolean noSparedCopy, double addOver) {
        this.noAddedDelete = noAddedDelete; this.noProtectedDelete = noProtectedDelete; this.noSparedCopy = noSparedCopy; this.addOver = addOver;
    }

    public ModelLimits(boolean noAddedDelete, boolean noProtectedDelete, boolean noSparedCopy) { this(noAddedDelete, noProtectedDelete, noSparedCopy, TasteModel.SURE); }

    public static final ModelLimits ALL = new ModelLimits(true, true, true);

    /**
     * The action the model gives this entry, or null to leave the suggestion. A delete it is over TasteModel.SURE sure is not
     * one is made smaller when it can be, else kept; a delete of its own is {@link #adds}, when it may add any. It never
     * changes keep into make smaller or back: its answers do not tell those apart.
     */
    public String action(FinalPlan.Entry e, TasteModel.Says s) {
        if (s == null) return null;
        if (!FinalPlan.DELETE.equals(e.suggestedAction)) return !noAddedDelete && adds(e, s) ? FinalPlan.DELETE : null;
        if (s.delete() || !s.sure()) return null;
        return noSparedCopy && s.copy ? null : FinalPlan.smaller(e.unit) != null ? FinalPlan.COMPRESS : FinalPlan.KEEP;
    }

    /**
     * Whether the model is sure enough of a delete the rules do not suggest, whether or not it may add one now. No strength
     * reaches people, favourites and ID documents: with their own limit off it still has to be over TasteModel.SURE sure.
     */
    public boolean adds(FinalPlan.Entry e, TasteModel.Says s) {
        if (s == null || FinalPlan.DELETE.equals(e.suggestedAction) || e.unit != null && e.unit.smallCopyOf != null) return false;      // a clean-up's smaller copy goes by its original
        if (Protection.of(e.file) != Protection.NONE) return !noProtectedDelete && s.pDelete > Math.max(addOver, TasteModel.SURE);
        return s.pDelete > addOver;
    }
}
