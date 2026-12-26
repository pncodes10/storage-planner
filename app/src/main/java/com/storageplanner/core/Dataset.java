package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Your choices on pictures, the one place they are kept for the trained model (TasteModel; TasteTrainer learns from
 * them on the phone). One row per picture, by path; a later choice replaces the earlier one. A row holds the picture's
 * tags (Features), what the rules suggested and what you really chose: delete, compress, keep or extra_compress ("small is
 * enough", a label of Train the model). It stays after the file is gone: what you deleted is what the model should learn.
 *
 * Every row is in one state, and all of them are one file, so a row can move but never be lost between two places:
 *  - NEW: not learned yet, the working set. A training round needs ROUND of them (due); beyond LAST the oldest count as
 *    learned without waiting;
 *  - LEARNED: the complete set, learned from in every training;
 *  - HELD: the share the model in use was compared on (TasteTrainer); that model never learned from them;
 *  - ASIDE: recorded, not learned from: a picture whose decision doesn't count for the training (learns), or a file that is
 *    no picture, where you changed what a rule suggested. The latter, and every change of yours, are for advice on your rules.
 *
 * Pure Java, one thread; the app saves it (toText, fromText).
 */
public final class Dataset {
    public enum State { NEW, LEARNED, HELD, ASIDE }

    /** Which decisions on pictures the model learns from: only those it wasn't sure of or got wrong; only those you made on purpose
     *  (YOU, LABEL), whether it knew them or not; every one. To try out: only those it wasn't sure of and got wrong; and the same two of
     *  the model's answers, but only where you decided on purpose. */
    public enum Learns { UNSURE, PURPOSE, ALL, MISSED, UNSURE_PURPOSE, MISSED_PURPOSE;
        boolean purpose() { return this == PURPOSE || this == UNSURE_PURPOSE || this == MISSED_PURPOSE; }
    }
    /** THE setting: everything that depends on it (what is new, what an earlier build left, the words in Settings) follows. Only tests change it. */
    public static Learns learns = Learns.UNSURE;

    /** Decided on purpose in the plan or a notification (a swipe, a tap, a button), changed or not; a Train the model label; only
     *  scrolled past, or marked with a whole section. Rows from before 4.7 that agree with the rule are SEEN: nobody can tell. */
    public static final String YOU = "you", LABEL = "label", SEEN = "seen";
    /** New rows a training round needs, and how many the second, last one needs (its model is taken whatever it scores). */
    public static final int ROUND = 200, LAST = 400;
    /** You can start a round yourself from this many, once before the one at ROUND and not on the way from there to LAST: with each look
     *  at a few rows held back a model can win by chance (26.7% at ROUND alone, 37.5% for both together, about half for a third look). */
    public static final int HAND = 50;
    /** At most this many rows; the oldest looked-at ones go first, then the oldest of all. New ones never. */
    public static final int MAX = 20000;
    private static final String HEADER = "storage-planner-dataset";

    public static final class Row {
        public final String path, place, type, label, source, rules, reason;
        public final long sizeKb, when;
        public final String[] tags;
        /** The rule behind the suggestion (its id), and for each number in its conditions the file's value and the rule's
         *  ("age_days 95.2 > 90"); "" when no rule suggested anything, and on rows from before 4.6. */
        public final String rule, saw;
        State state = State.NEW;

        public Row(String path, String place, String type, long sizeKb, String label, String source, String rules, String reason,
                   String rule, String saw, String[] tags, long when) {
            this.path = path; this.place = clean(place); this.type = clean(type); this.sizeKb = sizeKb; this.label = label; this.source = source;
            this.rules = TrainSet.isAction(rules) ? rules : FinalPlan.KEEP; this.reason = clean(reason); this.rule = clean(rule); this.saw = clean(saw);
            this.tags = tags == null ? new String[0] : tags; this.when = when;
        }

        public State state() { return state; }
        public boolean delete() { return FinalPlan.DELETE.equals(label); }
        Row seen() { Row r = new Row(path, place, type, sizeKb, label, SEEN, rules, reason, rule, saw, tags, when); r.state = state; return r; }
        /** You said so yourself (not a picture you only scrolled past). */
        public boolean own() { return !SEEN.equals(source); }
        boolean picture() { for (String t : tags) if (t.equals("kind=" + Tags.IMAGE)) return true; return false; }
        boolean usable() {
            return path != null && !path.isEmpty() && path.indexOf('\t') < 0 && path.indexOf('\n') < 0 && TrainSet.isLabel(label)
                    && (YOU.equals(source) || LABEL.equals(source) || SEEN.equals(source));
        }
    }

    private final LinkedHashMap<String, Row> by = new LinkedHashMap<String, Row>();
    /** A round was run on the new rows and its model was not better: the next one waits for LAST of them. */
    private boolean tried;
    /** You started a round yourself since the last one that started by itself, and it was not better. */
    private boolean hand;
    /** How many rows are NEW (a list of 20,000 is too long to count for every row that comes in). */
    private int fresh;
    /** The version of the published model these rows were last matched with (TasteTrainer.newBase); 0 = none yet. */
    private int base;

    public int size() { return by.size(); }
    public Row get(String path) { return by.get(path); }
    public Collection<Row> rows() { return Collections.unmodifiableCollection(by.values()); }
    public int count(State s) { if (s == State.NEW) return fresh; int n = 0; for (Row r : by.values()) if (r.state == s) n++; return n; }
    public List<Row> rows(State s) { List<Row> l = new ArrayList<Row>(); for (Row r : by.values()) if (r.state == s) l.add(r); return l; }
    public boolean tried() { return tried; }
    public int base() { return base; }
    public void matched(int version) { base = version; if (version == 0) hand = false; }

    /** Whether there are enough new rows for a training round (needed: how many that takes now). */
    public boolean due() { return count(State.NEW) >= needed(); }
    public int needed() { return tried ? LAST : ROUND; }
    /** Whether you can start a round yourself now; handLeft: or could, with enough new rows. */
    public boolean byHand() { return handLeft() && fresh >= HAND && !due(); }
    public boolean handLeft() { return !hand && !tried; }

    // ------------------------------------------------------------------ rows coming in

    /**
     * What a decision on a file becomes. A picture always gets a row: NEW when the model learns from it, else ASIDE. Another file only
     * when you changed what a rule suggested: ASIDE, else null (nothing to keep). says: the model's answer for the file, null =
     * none; purpose: you decided on it on purpose; chosen: you set the action (not the rules or the model).
     */
    public static State stateFor(TasteModel.Says says, String label, String rules, boolean picture, boolean purpose, boolean chosen) {
        if (picture) return teaches(says, label, purpose) ? State.NEW : State.ASIDE;
        return chosen && !FinalPlan.KEEP.equals(rules) && !label.equals(rules) ? State.ASIDE : null;
    }

    private static boolean teaches(TasteModel.Says says, String label, boolean purpose) {
        if (learns.purpose() && !purpose) return false;
        if (learns == Learns.PURPOSE || learns == Learns.ALL || says == null) return true;       // no answer: neither sure nor right
        boolean wrong = says.delete() != FinalPlan.DELETE.equals(label);
        return learns == Learns.MISSED || learns == Learns.MISSED_PURPOSE ? !says.sure() && wrong : !says.sure() || wrong;
    }

    /** Keeps a row; an earlier one of the same file goes. False when it is not usable. */
    public boolean put(Row r, State s) {
        if (!add(r, s)) return false;
        settle();
        return true;
    }

    /** Several rows at once: the limits are looked at once, at the end. */
    public void putAll(Map<Row, State> rows) {
        for (Map.Entry<Row, State> e : rows.entrySet()) add(e.getKey(), e.getValue());
        settle();
    }

    private boolean add(Row r, State s) {
        if (r == null || s == null || !r.usable()) return false;
        Row old = by.remove(r.path);
        if (old != null && old.state == State.NEW) fresh--;
        r.state = s;
        by.put(r.path, r);
        if (s == State.NEW) fresh++;
        return true;
    }

    /** At most LAST new rows (the oldest of more count as learned), at most MAX rows in all. One pass each. */
    private void settle() {
        if (fresh > LAST) for (Row x : by.values()) if (x.state == State.NEW) { x.state = State.LEARNED; if (--fresh == LAST) break; }
        if (by.size() > MAX) trim();
    }

    /**
     * After a clean-up: the rows of the files it carried out (own) and of the pictures you looked at and left (seen, new at
     * most as many as pictures it carried out, picked at random, the rest aside: one look down a long list must not outweigh
     * your choices). Added in random order, so what is held back later is not one evening's work. The same answer again for the
     * same file is no new one, unless it counts for the training only now. Scrolling past never replaces an answer given on
     * purpose, unless the file itself has changed. Returns how many are new.
     */
    public int addCleanup(Map<Row, State> own, Map<Row, State> seen, int pictures, Random rnd) {
        Map<Row, State> all = new java.util.IdentityHashMap<Row, State>(own);
        List<Row> l = new ArrayList<Row>(seen.keySet());
        Collections.shuffle(l, rnd);
        int left = pictures;
        for (Row r : l) all.put(r, seen.get(r) == State.NEW && left-- <= 0 ? State.ASIDE : seen.get(r));
        l.addAll(own.keySet());
        Collections.shuffle(l, rnd);
        int n = 0;
        for (Row r : l) if (come(r, all.get(r))) n++;
        settle();
        return n;
    }

    /** One row of a clean-up; true when it is a new one. */
    private boolean come(Row r, State s) {
        Row old = by.get(r.path);
        if (old != null && old.own() && !r.own() && old.sizeKb == r.sizeKb) return false;
        if (old != null && old.label.equals(r.label) && old.sizeKb == r.sizeKb && (old.state != State.ASIDE || s != State.NEW)) {      // the same answer again
            if (!old.own() && r.own()) add(r, old.state);                  // but on purpose this time
            return false;
        }
        return add(r, s) && s == State.NEW;
    }

    /** A Train the model label: kept unless the same label is already here, or you decided on the picture in the plan since. */
    public boolean label(Row r) {
        Row old = by.get(r.path);
        if (old != null && (YOU.equals(old.source) || old.label.equals(r.label) && old.state != State.ASIDE)) return false;
        return put(r, State.NEW);
    }

    private void trim() {
        for (int pass = 0; pass < 2; pass++) {
            Iterator<Row> it = by.values().iterator();
            while (by.size() > MAX && it.hasNext()) { Row r = it.next(); if (r.state != State.NEW && (pass == 1 || !r.own())) it.remove(); }
        }
    }

    /** Takes over what a training did with these rows: held back or learned from. Rows changed meanwhile stay as they are. */
    public void learned(Collection<Row> learned, Collection<Row> held) {
        for (Row r : by.values()) if (r.state == State.HELD) r.state = State.LEARNED;
        for (Row r : learned) if (by.get(r.path) == r) r.state = State.LEARNED;
        for (Row r : held) if (by.get(r.path) == r) r.state = State.HELD;
        recount();
        tried = hand = false;
    }

    private void recount() { fresh = 0; for (Row r : by.values()) if (r.state == State.NEW) fresh++; }

    /** The round's model was not better: the rows stay new and wait for more. A try with fewer than ROUND of them (debug builds) was no round. */
    public void notBetter() { if (fresh >= ROUND) { tried = true; hand = false; } }
    /** The same for a round you started yourself (byHand): the next one starts by itself. */
    public void notBetterByHand() { hand = true; }

    public void clear() { by.clear(); fresh = 0; tried = hand = false; }

    /**
     * Rows from before 4.7 (old), when a picture scrolled past was saved as one you decided: those that agree with the rule are
     * SEEN now. And, always, what another setting of learns has left: where only decisions on purpose count, what was only seen isn't
     * learned from any more; and where they all count, those the model knew already are new now, not aside for good.
     */
    void fit(boolean old) {
        for (Map.Entry<String, Row> e : by.entrySet()) {
            if (old && YOU.equals(e.getValue().source) && e.getValue().picture() && e.getValue().label.equals(e.getValue().rules)) e.setValue(e.getValue().seen());
            if (learns.purpose() && !e.getValue().own()) e.getValue().state = State.ASIDE;
            if ((learns == Learns.PURPOSE || learns == Learns.ALL) && e.getValue().own() && e.getValue().picture() && e.getValue().state == State.ASIDE) e.getValue().state = State.NEW;
        }
        recount();
        settle();
    }

    /** A copy to save or train on in another thread. */
    public Dataset copy() {
        Dataset d = new Dataset();
        for (Row r : by.values()) {
            Row c = new Row(r.path, r.place, r.type, r.sizeKb, r.label, r.source, r.rules, r.reason, r.rule, r.saw, r.tags, r.when);
            c.state = r.state;
            d.by.put(c.path, c);
        }
        d.tried = tried; d.hand = hand; d.base = base; d.fresh = fresh;
        return d;
    }

    /** One line: how many rows of each state. */
    public String counts() {
        return size() + " rows (" + count(State.NEW) + " new, " + count(State.LEARNED) + " learned, " + count(State.HELD) + " held back, " + count(State.ASIDE) + " aside)";
    }

    // ------------------------------------------------------------------ saving

    private static String clean(String s) { return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' '); }

    /** A header line, then per row: path, state, source, label, place, type, size kB, rules' action, reason, rule, what it saw, when, tags. */
    public String toText() {
        StringBuilder b = new StringBuilder(HEADER).append("\t1\t").append(tried ? "tried" : "-").append('\t').append(base).append('\t').append(hand ? "hand" : "-").append('\n');       // builds before 4.7 read four of these
        for (Row r : by.values())
            b.append(r.path).append('\t').append(r.state.name().toLowerCase(java.util.Locale.ROOT)).append('\t').append(r.source).append('\t').append(r.label).append('\t')
                    .append(r.place).append('\t').append(r.type).append('\t').append(r.sizeKb).append('\t').append(r.rules).append('\t').append(r.reason).append('\t')
                    .append(r.rule).append('\t').append(r.saw).append('\t').append(r.when).append('\t').append(TrainSet.join(r.tags)).append('\n');
        return b.toString();
    }

    /** Reads what toText wrote; bad lines are skipped. Null when it is not a dataset. */
    public static Dataset fromText(String text) {
        if (text == null || !text.startsWith(HEADER + "\t1\t")) return null;
        Dataset d = new Dataset();
        boolean first = true, old = false;
        for (String ln : text.split("\n")) {
            String[] p = ln.split("\t", -1);
            try {
                if (first) { first = false; d.tried = p[2].equals("tried"); d.base = Integer.parseInt(p[3]); old = p.length < 5; d.hand = !old && p[4].equals("hand"); continue; }
                if (p.length != 13) continue;
                Row r = new Row(p[0], p[4], p[5], Long.parseLong(p[6]), p[3], p[2], p[7], p[8], p[9], p[10], p[12].isEmpty() ? new String[0] : p[12].split(" "), Long.parseLong(p[11]));
                r.state = State.valueOf(p[1].toUpperCase(java.util.Locale.ROOT));
                if (r.usable()) d.by.put(r.path, r);
            } catch (RuntimeException bad) { if (d.by.isEmpty() && first) return null; }
        }
        d.fit(old);
        return d;
    }

    // ------------------------------------------------------------------ export (debug builds): for training on a computer

    private static final java.util.Set<String> LISTS = new java.util.HashSet<String>(java.util.Arrays.asList(Tags.CATEGORY, Tags.AREA, Tags.SOURCE, Tags.KIND,
            Tags.TEXT_READ, Tags.TEXT_AMOUNT, Tags.FILE_TYPE, Tags.CODE_TYPE, Tags.SCENE, Tags.MIRAGE_STYLE));

    /** The tags that may leave the phone in an export: numbers in ranges, yes/no, and words from the app's own fixed
     *  lists. Not what Mirage named, app names, or anything else that could hold a word from the picture. */
    static String[] closed(String[] tags) {
        List<String> out = new ArrayList<String>();
        for (String t : tags) {
            String id = Features.id(t);
            Tags.Type type = Tags.typeOf(id);
            if (type == Tags.Type.NUMBER || type == Tags.Type.FLAG || LISTS.contains(id)) out.add(t);
        }
        return out.toArray(new String[0]);
    }

    /** The reason as an export has it: the app's own rules by name, a rule of yours without its name. */
    static String reasonOut(String reason) { return reason == null ? "" : reason.startsWith(Rule.USER_PREFIX) ? "own rule" : reason; }

    /** The columns of "Train the model"'s CSV, then source and state. No file names: a short id made from the path. */
    public String csv() {
        StringBuilder b = new StringBuilder("n,id,place,file_type,size_kb,label,rules_action,rules_reason,tags,source,state\n");
        int n = 0;
        for (Row r : by.values()) {
            if (!r.picture()) continue;
            b.append(++n).append(',').append(TrainSet.csvLine(r.path, r.place, r.type, r.sizeKb, r.label, r.rules, r.reason, r.tags)).append(',').append(r.source).append(',')
                    .append(r.state.name().toLowerCase(java.util.Locale.ROOT)).append('\n');
        }
        return b.toString();
    }
}
