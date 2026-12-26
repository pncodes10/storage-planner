package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * What 4.6.1 and earlier knew of your choices, as the one dataset (Dataset). It was in three places: decisions.tsv (choices
 * on pictures in the plan, and pictures looked at and left), learner.tsv (every change of a suggestion, any file) and the
 * labels of Train the model. Only reads: the app keeps the old files.
 */
public final class OldChoices {
    private OldChoices() {}

    /** The dataset, and what went into it in words (for the log). */
    public static final class Moved {
        public final Dataset data = new Dataset();
        public String log = "";
    }

    /**
     * One row per picture: your own choice before a label before a picture you looked at, then the later one. All of them
     * count as learned (rows for the first training, not for a round of their own). Pictures you looked at and left are at
     * most as many as those you decided, picked at random; the rest, and those the old model was already sure of (weight
     * below 1), go aside. Rows about other files are left out: the model only knows pictures. The two categories a
     * picture had become one (OneCategory).
     */
    public static Moved move(String decisions, String learner, String labels, Map<String, TrainSet.Row> labelRows, Random rnd) {
        Moved m = new Moved();
        LinkedHashMap<String, Dataset.Row> by = new LinkedHashMap<String, Dataset.Row>();
        Map<Dataset.Row, Boolean> sure = new HashMap<Dataset.Row, Boolean>();
        int[] n = new int[6];                       // read: learner rows, of them not pictures, decisions, labels, labels without tags; weak ones
        // label <TAB> weight <TAB> suggested <TAB> reason <TAB> path <TAB> tags
        if (learner != null) for (String ln : learner.split("\n")) {
            String[] p = ln.split("\t", -1);
            if (p.length != 6) continue;
            try {
                String[] tags = tags(p[5]);
                Dataset.Row r = new Dataset.Row(p[4], value(tags, "area"), value(tags, "file_type"), 0, p[0], Double.parseDouble(p[1]) >= 1 ? Dataset.YOU : Dataset.SEEN,
                        p[2], p[3], "", "", tags, 0);
                n[0]++;
                if (!r.picture()) { n[1]++; continue; }
                add(by, r);
            } catch (NumberFormatException ignored) {}
        }
        // path, place, type, size kB, label, weight, rules' action, reason, when, tags, source (before 3.13: none, weight 1 was yours)
        if (decisions != null) for (String ln : decisions.split("\n")) {
            String[] p = ln.split("\t", -1);
            if (p.length != 10 && p.length != 11) continue;
            try {
                double w = Double.parseDouble(p[5]);
                boolean you = p.length == 11 ? p[10].equals("you") : w >= 1;
                Dataset.Row r = new Dataset.Row(p[0], p[1], p[2], Long.parseLong(p[3]), p[4], you ? Dataset.YOU : Dataset.SEEN, p[6], p[7], "", "", tags(p[9]), Long.parseLong(p[8]));
                n[2]++;
                if (!you && w < 1) sure.put(r, true);
                add(by, r);
            } catch (NumberFormatException ignored) {}
        }
        for (Map.Entry<String, String> e : TrainSet.labelsFromText(labels).entrySet()) {
            TrainSet.Row t = labelRows == null ? null : labelRows.get(e.getKey());
            n[3]++;
            if (t == null || t.tags == null) { n[4]++; continue; }
            TrainSet.Row one = new TrainSet.Row();
            one.type = t.type; one.sizeKb = t.sizeKb; one.rules = t.rules; one.reason = t.reason; one.tags = OneCategory.of(t.tags);
            add(by, TrainSet.datasetRow(e.getKey(), e.getValue(), one, 0));
        }
        int own = 0, label = 0;
        List<Dataset.Row> seen = new ArrayList<Dataset.Row>();
        for (Dataset.Row r : by.values()) {
            if (r.own()) { if (Dataset.LABEL.equals(r.source)) label++; else own++; }
            else if (!sure.containsKey(r)) seen.add(r);
        }
        Collections.shuffle(seen, rnd);
        java.util.Set<Dataset.Row> in = new java.util.HashSet<Dataset.Row>(seen.subList(0, Math.min(seen.size(), own + label)));
        for (Dataset.Row r : by.values()) m.data.put(r, r.own() || in.contains(r) ? Dataset.State.LEARNED : Dataset.State.ASIDE);
        m.data.fit(false);                                     // 4.6.1 noted which ones you set yourself
        m.log = "read " + n[2] + " plan decisions, " + n[0] + " changes (" + n[1] + " not pictures), " + n[3] + " labels (" + n[4] + " without tags); kept " + own + " you decided, "
                + label + " you labelled, " + in.size() + " of " + (by.size() - own - label) + " you looked at: " + m.data.counts();
        return m;
    }

    private static int rank(Dataset.Row r) { return Dataset.YOU.equals(r.source) ? 2 : Dataset.LABEL.equals(r.source) ? 1 : 0; }

    private static void add(Map<String, Dataset.Row> by, Dataset.Row r) {
        if (!r.usable()) return;
        Dataset.Row old = by.get(r.path);
        if (old != null && rank(old) > rank(r)) return;
        by.remove(r.path);
        by.put(r.path, r);
    }

    /** The saved tags with one category; 3.2.0 saved them crossed with the suggestion ("D|faces=0"). */
    private static String[] tags(String s) {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<String>();
        for (String t : s.split(" ")) { String b = t.substring(t.indexOf('|') + 1); if (!b.isEmpty()) out.add(b); }
        return OneCategory.of(out.toArray(new String[0]));
    }

    private static String value(String[] tags, String id) { for (String t : tags) if (t.startsWith(id + "=")) return t.substring(id.length() + 1); return ""; }
}
