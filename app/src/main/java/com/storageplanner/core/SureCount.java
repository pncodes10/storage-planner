package com.storageplanner.core;

/**
 * How often "over 90% sure" was right on this phone: counted on every picture a clean-up carried out, with the answer the
 * model in use had for it. Not on the dataset's rows: a picture the model was sure and right about never becomes one, so
 * there the right answers are missing. Starts again when another model comes into use.
 */
public final class SureCount {
    /** Sure it was a delete, sure it was not one, and how many of each you decided so too. */
    public int deletes, deletesRight, others, othersRight;

    /** A picture you decided on (action: what became of it), with the model's answer; null, or not sure: not counted. */
    public void add(TasteModel.Says s, String action) {
        if (s == null || !s.sure()) return;
        boolean did = FinalPlan.DELETE.equals(action);
        if (s.delete()) { deletes++; if (did) deletesRight++; }
        else { others++; if (!did) othersRight++; }
    }

    public int size() { return deletes + others; }

    /** "Over 90% sure on 60 pictures you cleaned up, right on 55 (92%): "delete" 12 of 13, "not a delete" 43 of 47". */
    public String words() {
        if (size() == 0) return "";
        int right = deletesRight + othersRight;
        return "Over " + Math.round(100 * TasteModel.SURE) + "% sure on " + size() + (size() == 1 ? " picture" : " pictures") + " you cleaned up, right on " + right + " (" + Math.round(100.0 * right / size())
                + "%): \"delete\" " + deletesRight + " of " + deletes + ", \"not a delete\" " + othersRight + " of " + others;
    }

    public String toText() { return deletes + "," + deletesRight + "," + others + "," + othersRight; }

    /** Reads toText; anything else is an empty count. */
    public static SureCount fromText(String text) {
        SureCount c = new SureCount();
        try {
            String[] p = text.split(",");
            int a = Integer.parseInt(p[0]), b = Integer.parseInt(p[1]), d = Integer.parseInt(p[2]), e = Integer.parseInt(p[3]);
            if (b >= 0 && a >= b && e >= 0 && d >= e) { c.deletes = a; c.deletesRight = b; c.others = d; c.othersRight = e; }
        } catch (RuntimeException none) {}
        return c;
    }
}
