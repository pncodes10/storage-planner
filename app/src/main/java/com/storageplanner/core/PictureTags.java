package com.storageplanner.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What the app knows about one picture, in readable groups (the "Show tags" panel): its kind, scene, what Mirage saw, people,
 * the text read in it, plan tags, and the terms the search index holds for it, with the ones the current search matched.
 * Pure Java; nothing here decides anything.
 */
public final class PictureTags {
    private PictureTags() {}

    /** Longest text shown before "Show all". */
    public static final int TEXT_SHORT = 160;
    /** Most words of the picture's text listed among the search terms. */
    public static final int WORDS_SHOWN = 24;

    public static final class Item {
        public final String label;
        /** Second line: a score, a share, where it comes from; "" when none. */
        public final String detail;
        /** The search term this stands for ("obj:dog"); null when it cannot be searched. A tap adds it to the search. */
        public final String term;
        /** The current search matched it. */
        public final boolean matched;
        /** The whole text when label is a shortened form of it; null otherwise. */
        public final String full;

        Item(String label, String detail, String term, boolean matched, String full) {
            this.label = label; this.detail = detail == null ? "" : detail; this.term = term; this.matched = matched; this.full = full;
        }
        @Override public String toString() { return label + (detail.isEmpty() ? "" : " (" + detail + ")") + (matched ? " *" : ""); }
    }

    public static final class Group {
        public final String title;
        public final List<Item> items = new ArrayList<Item>();
        /** True for a group of tags shown as chips; false for lines of text. */
        public final boolean chips;
        Group(String title, boolean chips) { this.title = title; this.chips = chips; }
        public Item find(String label) { for (Item i : items) if (i.label.equals(label)) return i; return null; }
    }

    /** Whether this index term is matched by what is being searched for ({@code q} may be null: nothing matched). */
    public static boolean matches(String term, PictureQuery q) {
        if (q == null || term == null) return false;
        if (q.terms.contains(term)) return true;
        int c = term.indexOf(':');
        String ns = c < 0 ? "" : term.substring(0, c), value = term.substring(c + 1);
        for (int i = 0; i < q.words.size(); i++) {
            String w = q.words.get(i);
            boolean partial = q.lastPartial && i == q.words.size() - 1;
            for (TagLexicon.Alt a : TagLexicon.alternatives(w)) if (a.term.equals(term)) return true;
            String ws = TagLexicon.singular(w);
            for (String part : value.split(" ")) {
                if (part.isEmpty()) continue;
                if (part.equals(w) || TagLexicon.singular(part).equals(ws)) return true;
                if (partial && w.length() >= 2 && (part.startsWith(w) || part.startsWith(ws))) return true;
            }
        }
        return false;
    }

    private static int pct(double v) { return (int) Math.round(v * 100); }

    private static String share(Float c) { return c == null || c >= 1f ? "" : pct(c) + "%"; }

    private static boolean has(String s) { return s != null && !s.isEmpty(); }

    /**
     * The groups for a picture. {@code plan} are the file's tags as the rules see them (may be null), {@code flags} adds the
     * plan flags the index holds (duplicate, blurry, ...), {@code q} is the search that found it (may be null).
     */
    public static List<Group> of(FileItem f, Tags.T plan, PictureIndex.Flags flags, PictureQuery q) {
        List<Group> out = new ArrayList<Group>();
        Map<String, Float> terms = PictureIndex.termsOf(f, flags);
        boolean id = PhotoCategory.ID.equals(f.category);

        // kind of picture
        Group kind = new Group("Kind of picture", true);
        if (f.category == null) kind.items.add(new Item("Not sorted yet", "Analyse to sort it", null, false, null));
        else {
            kind.items.add(new Item(PictureIndex.label("cat:" + f.category), PhotoCategory.label(f.category), "cat:" + f.category, matches("cat:" + f.category, q), null));
            if (has(f.v3Category) && !f.v3Category.equals(f.category))
                kind.items.add(new Item(PictureIndex.label("cat:" + f.v3Category), "Mirage's view", "cat:" + f.v3Category, matches("cat:" + f.v3Category, q), null));
        }
        out.add(kind);

        // scene
        String sc = Scene.of(f);
        Group scene = new Group("Scene", true);
        if (sc == null) scene.items.add(new Item("Not looked at yet", "", null, false, null));
        else if (!Scene.OTHER.equals(sc)) {
            Float c = terms.get("scene:" + sc);
            scene.items.add(new Item(sc, share(c).isEmpty() ? "" : share(c) + " sure", "scene:" + sc, matches("scene:" + sc, q), null));
        } else scene.items.add(new Item("other", "no clear scene", null, false, null));
        if (f.aesthetic >= 0) scene.items.add(new Item("Look score " + String.format(Locale.US, "%.1f", f.aesthetic) + " of 10", "", null, false, null));
        out.add(scene);

        // Mirage
        Group mirage = new Group("Seen by Mirage", true);
        if (f.mirageVersion <= 0) mirage.items.add(new Item("Mirage has not tagged this picture yet", "Download Mirage, then analyse again", null, false, null));
        else {
            if (has(f.mirageObjects)) {
                String[] o = f.mirageObjects.split(",");
                boolean scored = f.mirageScores != null && f.mirageScores.length == o.length;
                Set<String> said = new LinkedHashSet<String>(), concepts = new LinkedHashSet<String>(), groups = new LinkedHashSet<String>();
                Map<String, String> from = new HashMap<String, String>();
                for (int k = 0; k < o.length; k++) {
                    String nm = TagLexicon.normalize(o[k]);
                    if (nm.isEmpty()) continue;
                    String t = "obj:" + nm;
                    mirage.items.add(new Item(nm, scored ? pct(f.mirageScores[k]) + "%" : "", t, matches(t, q), null));
                    said.add(nm);
                    MirageGroups.Result r = MirageGroups.of(nm);
                    if (!r.concept.isEmpty() && !said.contains(r.concept) && concepts.add(r.concept)) from.put("c:" + r.concept, nm);
                    if (r.group != null) groups.add(r.group);
                }
                // what Mirage's words come to: a concept only where it is another word than the ones it said, then the groups
                for (String c : concepts) {
                    if (said.contains(c)) continue;
                    String t = "concept:" + c;
                    mirage.items.add(new Item(c, "same as " + from.get("c:" + c), t, matches(t, q), null));
                }
                for (String g : groups) {
                    String t = "group:" + g;
                    mirage.items.add(new Item(g, "group", t, matches(t, q), null));
                }
            }
            for (Map.Entry<String, String> e : MirageScene.words(f.mirageScene).entrySet()) {   // each value word once, with its field
                String t = "scene:" + e.getKey();
                if (terms.containsKey(t)) mirage.items.add(new Item(e.getKey(), MirageScene.readable(e.getValue()), t, matches(t, q), null));
            }
            if (has(f.mirageStyle) && !AlgorithmV3.UNSPECIFIED.equals(f.mirageStyle))
                mirage.items.add(new Item(f.mirageStyle, "style", "style:" + f.mirageStyle, matches("style:" + f.mirageStyle, q), null));
            if (f.miragePeople >= 0) mirage.items.add(new Item(f.miragePeople + (f.miragePeople == 1 ? " person" : " people"), "named by Mirage", null, false, null));
            if (mirage.items.isEmpty()) mirage.items.add(new Item("Mirage looked and named nothing", "", null, false, null));
        }
        out.add(mirage);

        // people
        Group people = new Group("People", true);
        if (f.faces >= 0) {
            people.items.add(new Item(f.faces == 0 ? "no faces" : f.faces + (f.faces == 1 ? " face" : " faces"), "",
                    f.faces == 0 ? "faces:none" : f.faces == 1 ? "faces:1+" : f.faces == 2 ? "faces:2" : "faces:3+",
                    matches(f.faces == 0 ? "faces:none" : f.faces == 1 ? "faces:1+" : f.faces == 2 ? "faces:2" : "faces:3+", q), null));
            if (f.smiling >= 0 && f.faces > 0) people.items.add(new Item(f.smiling + " smiling", "", null, false, null));
            if (f.looking >= 0 && f.faces > 0) people.items.add(new Item(f.looking + " looking at the camera", "", null, false, null));
        } else people.items.add(new Item("Faces not looked for", "", null, false, null));
        out.add(people);

        // text and codes
        Group text = new Group("Text and codes", false);
        if (id) text.items.add(new Item("Text is never kept for ID documents", "", null, false, null));
        else if (has(f.text)) {
            String t = f.text.trim();
            if (t.length() > TEXT_SHORT) text.items.add(new Item(t.substring(0, TEXT_SHORT).trim() + "…", "text read in the picture", null, false, t));
            else text.items.add(new Item(t, "text read in the picture", null, false, null));
        } else if (f.textPending) text.items.add(new Item("Text not read yet", "", null, false, null));
        else text.items.add(new Item("No text read", "", null, false, null));
        if (has(f.code)) text.items.add(new Item("QR code or barcode: " + f.code, "", null, false, null));
        out.add(text);

        // plan tags: what the rules see
        Group rules = new Group("Plan tags", true);
        if (plan != null) {
            for (Tags.Entry e : plan.shown()) if (e.flag && e.on) rules.items.add(new Item(e.label, "", null, false, null));
        }
        if (rules.items.isEmpty()) rules.items.add(new Item("None (not a duplicate, blurry or similar)", "", null, false, null));
        out.add(rules);

        // the search index
        Group index = new Group("Search terms", true);
        int words = 0, extra = 0;
        for (Map.Entry<String, Float> e : terms.entrySet()) {
            String t = e.getKey();
            if (t.startsWith("w:") && ++words > WORDS_SHOWN) { extra++; continue; }
            if (id && t.startsWith("w:")) continue;
            if (t.startsWith("concept:") && terms.containsKey("obj:" + t.substring(8))) continue;      // same word as the object: shown once
            index.items.add(new Item(PictureIndex.label(t), PictureIndex.source(t) + (share(e.getValue()).isEmpty() ? "" : " · " + share(e.getValue())), t, matches(t, q), null));
        }
        if (extra > 0) index.items.add(new Item("+" + extra + " more words", "", null, false, null));
        if (index.items.isEmpty()) index.items.add(new Item("Not in the search yet", "Analyse to make it searchable", null, false, null));
        out.add(index);
        return out;
    }

    /** How many tags in these groups the search matched. */
    public static int matched(List<Group> l) {
        int n = 0;
        for (Group g : l) if (g.title.equals("Search terms")) for (Item i : g.items) if (i.matched) n++;
        return n;
    }
}
