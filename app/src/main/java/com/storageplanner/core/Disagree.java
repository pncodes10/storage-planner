package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Where the trained model and the rules disagree about deleting a picture, both ways, for the developer screen (app/
 * ModelRulesScreen). Reads the plan's entries and the model's answers and changes nothing. A file with a choice of yours, one
 * done in an earlier clean-up, or a clean-up's smaller copy of a file that is still there is left out: neither the model nor the rules decide there. Pure Java.
 */
public final class Disagree {
    /** The model says delete (over 50 %), the rules don't. NOW: sure enough at this strength, so the plan gets it when the model may add deletes. */
    public final List<FinalPlan.Entry> now = new ArrayList<FinalPlan.Entry>();
    /** Sure enough only at a stronger setting. */
    public final List<FinalPlan.Entry> stronger = new ArrayList<FinalPlan.Entry>();
    /** Not sure enough at any strength. */
    public final List<FinalPlan.Entry> unsure = new ArrayList<FinalPlan.Entry>();
    /** People, favourites and ID documents: never, at any strength. */
    public final List<FinalPlan.Entry> kept = new ArrayList<FinalPlan.Entry>();

    /** The rules say delete, the model doesn't. Taken out of delete: it is over 90 % sure. */
    public final List<FinalPlan.Entry> spared = new ArrayList<FinalPlan.Entry>();
    /** As sure, but an extra copy, whose original stays: it still goes. */
    public final List<FinalPlan.Entry> copies = new ArrayList<FinalPlan.Entry>();
    /** Not sure enough: it still goes. */
    public final List<FinalPlan.Entry> goes = new ArrayList<FinalPlan.Entry>();

    /** Disagreements left out because you chose for the file yourself. */
    public int yours;
    /** Pictures the model has an answer for. */
    public int looked;

    public static Disagree of(List<FinalPlan.Entry> plan, Map<String, TasteModel.Says> says, ModelLimits limits) {
        Disagree d = new Disagree();
        double strongest = ModelLimits.ADD_OVER[ModelLimits.ADD_OVER.length - 1];
        for (FinalPlan.Entry e : plan) {
            TasteModel.Says s = says == null ? null : says.get(e.file.rel);
            if (s == null || e.settled || e.unit != null && e.unit.smallCopyOf != null) continue;
            d.looked++;
            boolean rules = FinalPlan.DELETE.equals(e.suggestedAction);
            if (s.delete() == rules) continue;
            if (e.chosen) { d.yours++; continue; }
            if (!rules) (limits.adds(e, s) ? d.now : Protection.of(e.file) != Protection.NONE ? d.kept : s.pDelete > strongest ? d.stronger : d.unsure).add(e);
            else (!s.sure() ? d.goes : limits.noSparedCopy && s.copy ? d.copies : d.spared).add(e);
        }
        for (List<FinalPlan.Entry> l : java.util.Arrays.asList(d.now, d.stronger, d.unsure, d.kept, d.spared, d.copies, d.goes)) sort(l, says);
        return d;
    }

    /** Where the model is surest first. */
    private static void sort(List<FinalPlan.Entry> l, final Map<String, TasteModel.Says> says) {
        Collections.sort(l, new Comparator<FinalPlan.Entry>() {
            public int compare(FinalPlan.Entry x, FinalPlan.Entry y) {
                int c = Double.compare(sure(says.get(y.file.rel)), sure(says.get(x.file.rel)));
                return c != 0 ? c : x.file.rel.compareTo(y.file.rel);
            }
        });
    }

    /** How sure it is of its answer, delete or not. */
    public static double sure(TasteModel.Says s) { return Math.max(s.pDelete, 1 - s.pDelete); }

    public int modelDeletes() { return now.size() + stronger.size() + unsure.size() + kept.size(); }
    public int rulesDelete() { return spared.size() + copies.size() + goes.size(); }

    public static long bytes(List<FinalPlan.Entry> l) { long b = 0; for (FinalPlan.Entry e : l) b += e.file.size; return b; }
}
