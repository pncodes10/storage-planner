package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Search over the tags the analysis already stored on each picture (nothing is measured again): category, words read in the
 * picture (OCR) and in a QR code, the scene network's group, what Mirage named (with its score when kept), faces, the rule
 * tags (duplicate, blurry, screenshot, favourite...) and the file name. What Mirage named is indexed three ways (see MirageGroups):
 * as it said it (obj:suv), as a common word (concept:car) and as a broad group (group:vehicle), so "car" finds an suv and "vehicle"
 * finds it too, while "man" and "woman" stay two words that share the group person. Only analysed pictures are in the index.
 *
 * Every tag is a namespaced term ("obj:dog", "scene:pet", "cat:receipt", "flag:blurry", "faces:1+", "w:swiggy", "name:holi",
 * "style:drawn") with a posting list of the pictures that have it (and a confidence per picture). The vocabulary is sorted;
 * a typed word matches a tag word by its start ("car" finds car and card, not scarf), several words must all match, and
 * the results are ranked by field weight x confidence, with a small bonus for newer pictures. Built once per analysis (on a
 * thread), then read only.
 */
public final class PictureIndex {
    /** Rule tags of a picture that live outside FileItem (duplicate, blurry, ...), as names without the "flag:" prefix. */
    public interface Flags { void flags(FileItem f, Collection<String> out); }

    /** How much of the phone's pictures the index covers. */
    public static final class Coverage {
        public int total;       // pictures that analysis sorts (photos, screenshots, downloads...)
        public int analysed;    // of those, analysed (searchable)
        public int mirage;      // of the analysed, looked at by Mirage
        public int pending() { return total - analysed; }
    }

    /** A tag to offer: its term, the words to show and how many pictures have it. */
    public static final class Suggestion {
        public final String term, label;
        public final int count;
        Suggestion(String term, String label, int count) { this.term = term; this.label = label; this.count = count; }
        @Override public String toString() { return label + " · " + count; }
    }

    static final String[] NS = {"obj", "cat", "w", "scene", "faces", "flag", "style", "name", "concept", "group"};
    static final float[] NS_WEIGHT = {1.0f, 0.9f, 0.8f, 0.7f, 0.7f, 0.6f, 0.6f, 0.5f, 0.95f, 0.75f};
    private static final float PREFIX_FACTOR = 0.85f, RECENCY = 0.05f;
    private static final float MIRAGE_UNSCORED = 0.9f;

    private final FileItem[] pics;                    // newest first
    private final long[] when;
    private final String[] names;                     // term -> name
    private final int[][] ids;                        // term -> picture numbers, ascending
    private final float[][] conf;                     // term -> confidence per picture; null = all 1
    private final Map<String, Integer> termOf;
    private final String[] keys;                      // sorted "key\u0001termNumber": word-starts of every term's value
    private final Coverage coverage;

    // ------------------------------------------------------------------ building
    private static final class Post {
        int[] ids = new int[4]; float[] conf = new float[4]; int n; boolean one = true;
        void add(int pic, float c) {
            if (n > 0 && ids[n - 1] == pic) { if (c > conf[n - 1]) conf[n - 1] = c; if (c != 1f) one = false; return; }
            if (n == ids.length) { ids = Arrays.copyOf(ids, n * 2); conf = Arrays.copyOf(conf, n * 2); }
            ids[n] = pic; conf[n] = c; n++;
            if (c != 1f) one = false;
        }
    }

    /** Indexes the analysed pictures among {@code files} and counts how many pictures are not analysed yet. */
    public static PictureIndex build(Collection<FileItem> files, Flags flags) {
        Coverage cov = new Coverage();
        List<FileItem> list = new ArrayList<FileItem>();
        for (FileItem f : files) {
            if (!Tags.IMAGE.equals(Tags.kind(f))) continue;
            boolean analysed = f.category != null && !f.pending;
            if (f.area != null && PhotoCategory.sortable(f) || analysed) cov.total++;
            if (!analysed) continue;
            cov.analysed++;
            if (f.mirageVersion > 0) cov.mirage++;
            list.add(f);
        }
        Collections.sort(list, new Comparator<FileItem>() {
            public int compare(FileItem x, FileItem y) { return Long.compare(whenOf(y), whenOf(x)); }
        });
        return new PictureIndex(list.toArray(new FileItem[0]), flags, cov);
    }

    /**
     * Every tag the index holds for this one picture, by term ("obj:dog") with its confidence (1 when the tag is certain).
     * Built the same way as the index, so it shows exactly what a search can find; empty when the picture is not analysed.
     */
    public static Map<String, Float> termsOf(FileItem f, Flags flags) {
        Map<String, Float> out = new java.util.TreeMap<String, Float>();
        if (f == null || f.category == null || f.pending) return out;
        PictureIndex one = new PictureIndex(new FileItem[]{f}, flags, new Coverage());
        for (int t = 0; t < one.names.length; t++) out.put(one.names[t], one.conf[t] == null ? 1f : one.conf[t][0]);
        return out;
    }

    static long whenOf(FileItem f) { return f.taken > 0 ? f.taken : f.mtime; }

    private PictureIndex(FileItem[] pics, Flags flags, Coverage cov) {
        this.pics = pics; this.coverage = cov;
        when = new long[pics.length];
        Map<String, Post> m = new HashMap<String, Post>(1 << 14);
        List<String> fl = new ArrayList<String>();
        for (int i = 0; i < pics.length; i++) {
            FileItem f = pics[i];
            when[i] = whenOf(f);
            tag(m, i, f);
            if (flags != null) { fl.clear(); flags.flags(f, fl); for (String x : fl) put(m, "flag:" + x, i, 1f); }
        }
        int n = m.size();
        names = new String[n]; ids = new int[n][]; conf = new float[n][];
        String[] sorted = m.keySet().toArray(new String[0]);
        Arrays.sort(sorted);
        termOf = new HashMap<String, Integer>(n * 2);
        List<String> kk = new ArrayList<String>(n * 2);
        for (int t = 0; t < n; t++) {
            Post p = m.get(sorted[t]);
            names[t] = sorted[t];
            ids[t] = Arrays.copyOf(p.ids, p.n);
            conf[t] = p.one ? null : Arrays.copyOf(p.conf, p.n);
            termOf.put(names[t], t);
            String v = value(names[t]);
            kk.add(v + "\u0001" + t);
            for (int i = 0; i < v.length() - 1; i++) if (v.charAt(i) == ' ') kk.add(v.substring(i + 1) + "\u0001" + t);
        }
        keys = kk.toArray(new String[0]);
        Arrays.sort(keys);
    }

    private static void put(Map<String, Post> m, String term, int pic, float c) {
        Post p = m.get(term);
        if (p == null) { p = new Post(); m.put(term, p); }
        p.add(pic, c);
    }

    private static final java.util.Set<String> NAME_NOISE = new java.util.HashSet<String>(Arrays.asList(
            "img", "jpg", "jpeg", "png", "webp", "heic", "pxl", "dsc", "mvimg", "photo", "image", "pic", "wa", "copy", "edited", "the"));

    private static void tag(Map<String, Post> m, int i, FileItem f) {
        if (f.category != null) put(m, "cat:" + f.category, i, 1f);
        if (f.v3Category != null && !f.v3Category.equals(f.category)) put(m, "cat:" + f.v3Category, i, 0.8f);
        words(m, "w:", f.text, i, 1f, 300);
        words(m, "w:", f.code, i, 1f, 40);
        // scene network
        String sc = Scene.of(f);
        if (sc != null && !Scene.OTHER.equals(sc)) {
            float c = 1f;
            if (f.scene != null && !Scene.DOCUMENT.equals(sc) && !Scene.SELFIE.equals(sc)) {
                if (Scene.SKY.equals(sc)) c = f.scene.length > Scene.GROUPS.length ? f.scene[Scene.GROUPS.length] : 0.5f;
                else for (int g = 0; g < Scene.GROUPS.length && g < f.scene.length; g++) if (Scene.GROUPS[g].equals(sc)) c = f.scene[g];
            }
            put(m, "scene:" + sc, i, clamp(c));
        }
        // Mirage
        if (f.mirageVersion > 0) {
            if (f.mirageObjects != null && !f.mirageObjects.isEmpty()) {
                String[] o = f.mirageObjects.split(",");
                boolean scored = f.mirageScores != null && f.mirageScores.length == o.length;
                for (int k = 0; k < o.length; k++) {
                    String nm = TagLexicon.normalize(o[k]);
                    if (nm.isEmpty()) continue;
                    float c = scored ? clamp(f.mirageScores[k]) : MIRAGE_UNSCORED;
                    put(m, "obj:" + nm, i, c);
                    // what Mirage said, its concept ("suv" is a "car") and its group ("vehicle"); a group is as sure as its best object
                    MirageGroups.Result r = MirageGroups.of(nm);
                    if (!r.concept.isEmpty()) put(m, "concept:" + r.concept, i, c);
                    if (r.group != null) put(m, "group:" + r.group, i, c);
                }
            }
            if (f.mirageScene != null && !f.mirageScene.isEmpty())
                for (String w : MirageScene.words(f.mirageScene).keySet()) put(m, "scene:" + w, i, 0.8f);   // the values only, never a field name
            if (f.mirageStyle != null && !AlgorithmV3.UNSPECIFIED.equals(f.mirageStyle)) put(m, "style:" + f.mirageStyle, i, 0.8f);
        }
        // faces: counted by the face detector, and people Mirage named
        int faces = Math.max(f.faces, f.mirageVersion > 0 ? f.miragePeople : -1);
        if (faces >= 1) put(m, "faces:1+", i, 1f);
        if (faces == 2) put(m, "faces:2", i, 1f);
        if (faces >= 3) put(m, "faces:3+", i, 1f);
        if (f.faces == 0 && (f.mirageVersion == 0 || f.miragePeople <= 0)) put(m, "faces:none", i, 1f);
        // file name
        for (String w : TagLexicon.words(f.name())) {
            if (w.length() < 3 || NAME_NOISE.contains(w) || isDigits(w) || hasDigit(w)) continue;
            put(m, "name:" + w, i, 1f);
        }
    }

    private static void words(Map<String, Post> m, String ns, String text, int pic, float c, int cap) {
        if (text == null || text.isEmpty()) return;
        int n = 0;
        for (String w : TagLexicon.words(text)) {
            if (w.length() < 2 || w.length() > 24 || w.length() < 3 && isDigits(w)) continue;
            put(m, ns + w, pic, c);
            if (++n >= cap) break;
        }
    }

    private static boolean isDigits(String w) { for (int i = 0; i < w.length(); i++) if (!Character.isDigit(w.charAt(i))) return false; return true; }
    private static boolean hasDigit(String w) { for (int i = 0; i < w.length(); i++) if (Character.isDigit(w.charAt(i))) return true; return false; }
    private static float clamp(float c) { return c != c ? 0.5f : c < 0.05f ? 0.05f : c > 1f ? 1f : c; }

    // ------------------------------------------------------------------ terms
    private static String ns(String term) { int c = term.indexOf(':'); return c < 0 ? "" : term.substring(0, c); }
    private static String value(String term) { return term.substring(term.indexOf(':') + 1); }
    private static float weight(String term) {
        String n = ns(term);
        for (int i = 0; i < NS.length; i++) if (NS[i].equals(n)) return NS_WEIGHT[i];
        return 0.5f;
    }

    /** The words to show for a term: "obj:traffic light" is "traffic light", "faces:1+" is "people". */
    public static String label(String term) {
        String n = ns(term), v = value(term);
        if (n.equals("faces")) return v.equals("1+") ? "people" : v.equals("2") ? "two people" : v.equals("3+") ? "group" : "no people";
        if (n.equals("cat")) {
            switch (v) {
                case PhotoCategory.QR: return "QR code";
                case PhotoCategory.OTP: return "one-time code";
                case PhotoCategory.ID: return "ID document";
                case PhotoCategory.PEOPLE: return "people photo";
                case PhotoCategory.PHOTO: return "photo";
                default: return v;
            }
        }
        if (n.equals("flag")) {
            if (v.equals("sent_copy")) return "sent copy";
            if (v.equals("burst_extra")) return "burst extra";
            if (v.equals("code")) return "has QR code";
            return v;
        }
        return v;
    }

    /** Where a tag comes from, for a second line under a chip ("text in picture", "Mirage", ...). */
    public static String source(String term) {
        switch (ns(term)) {
            case "obj": return "seen by Mirage";
            case "concept": return "what Mirage saw, as a common word";
            case "group": return "kind of thing Mirage saw";
            case "w": return "text in picture";
            case "scene": return "scene";
            case "faces": return "faces";
            case "cat": return "kind of picture";
            case "flag": return "plan tag";
            case "style": return "style";
            case "name": return "file name";
            default: return "";
        }
    }

    public int size() { return pics.length; }
    public int vocabulary() { return names.length; }
    public Coverage coverage() { return coverage; }
    public FileItem picture(int i) { return pics[i]; }

    /** How many pictures have this tag (0 when none or unknown). */
    public int count(String term) { Integer t = termOf.get(term); return t == null ? 0 : ids[t].length; }

    // ------------------------------------------------------------------ matching
    private static int lower(String[] a, String x) {
        int lo = 0, hi = a.length;
        while (lo < hi) { int mid = (lo + hi) >>> 1; if (a[mid].compareTo(x) < 0) lo = mid + 1; else hi = mid; }
        return lo;
    }

    /** Terms whose value has a word that equals (or starts with) {@code w}, with a weight for the match. */
    private void byKey(String w, boolean prefix, float factor, Map<Integer, Float> out) {
        String from = prefix ? w : w + "\u0001";
        for (int i = lower(keys, from); i < keys.length && keys[i].startsWith(from); i++) {
            int t = Integer.parseInt(keys[i].substring(keys[i].indexOf('\u0001') + 1));
            float x = weight(names[t]) * factor;
            Float old = out.get(t);
            if (old == null || old < x) out.put(t, x);
        }
    }

    /** What a typed word may mean: tags with that word, and the synonym table's tags that exist. Null when nothing. */
    private Map<Integer, Float> concept(String word, boolean partial) {
        Map<Integer, Float> m = new HashMap<Integer, Float>();
        String s = TagLexicon.singular(word);
        List<String> forms = new ArrayList<String>(Arrays.asList(word));
        if (!s.equals(word)) forms.add(s);
        if (!word.endsWith("s")) { forms.add(word + "s"); if (word.endsWith("y")) forms.add(word.substring(0, word.length() - 1) + "ies"); }
        for (String f : forms) byKey(f, false, f.equals(word) || f.equals(s) ? 1f : 0.9f, m);
        if (partial && word.length() >= 2) { byKey(word, true, PREFIX_FACTOR, m); if (!s.equals(word) && s.length() >= 2) byKey(s, true, PREFIX_FACTOR, m); }
        for (TagLexicon.Alt a : TagLexicon.alternatives(word)) {
            Integer t = termOf.get(a.term);
            if (t == null) continue;
            float x = weight(a.term) * a.weight;
            Float old = m.get(t);
            if (old == null || old < x) m.put(t, x);
        }
        return m.isEmpty() ? null : m;
    }

    private float[] scores(Map<Integer, Float> terms) {
        float[] sc = new float[pics.length];
        for (Map.Entry<Integer, Float> e : terms.entrySet()) {
            int t = e.getKey(); float w = e.getValue();
            int[] id = ids[t]; float[] c = conf[t];
            for (int k = 0; k < id.length; k++) { float x = w * (c == null ? 1f : c[k]); if (x > sc[id[k]]) sc[id[k]] = x; }
        }
        return sc;
    }

    /**
     * The pictures that match, best first: every typed word and picked tag must match (AND); a picture's score is the sum of
     * its best match per word (field weight x confidence) plus a small bonus for newer pictures. Without words or tags the
     * result is every analysed picture inside the limits, newest first.
     */
    public List<FileItem> search(PictureQuery q) {
        int n = pics.length;
        List<float[]> parts = new ArrayList<float[]>();
        for (String t : q.terms) {
            Integer ti = termOf.get(t);
            if (ti == null) return new ArrayList<FileItem>();
            parts.add(scores(Collections.singletonMap(ti, weight(t))));
        }
        for (int i = 0; i < q.words.size(); i++) {
            boolean last = i == q.words.size() - 1;
            String w = q.words.get(i);
            boolean partial = last && q.lastPartial;
            Map<Integer, Float> c = concept(w, partial);
            if (c == null) { if (partial && w.length() < 2) continue; return new ArrayList<FileItem>(); }      // one letter typed: not a search yet
            parts.add(scores(c));
        }
        long[] keyed = new long[n];
        int found = 0;
        for (int i = 0; i < n; i++) {
            if (when[i] < q.dateFrom || when[i] > q.dateTo) continue;
            long sz = pics[i].size;
            if (sz < q.minSize || sz > q.maxSize) continue;
            float s = 0; boolean ok = true;
            for (float[] p : parts) { if (p[i] <= 0) { ok = false; break; } s += p[i]; }
            if (!ok) continue;
            s += RECENCY * (1f - i / (float) Math.max(1, n));
            keyed[found++] = ((long) (s * 100000f) << 32) | (0x7fffffffL - i);      // higher score first, then newer (lower number)
        }
        Arrays.sort(keyed, 0, found);
        List<FileItem> out = new ArrayList<FileItem>(found);
        for (int k = found - 1; k >= 0; k--) out.add(pics[(int) (0x7fffffffL - (keyed[k] & 0x7fffffffL))]);
        return out;
    }

    // ------------------------------------------------------------------ suggestions
    private List<Suggestion> pick(Map<Integer, Float> terms, int n, boolean skipNoisy) {
        List<Object[]> l = new ArrayList<Object[]>();
        for (Map.Entry<Integer, Float> e : terms.entrySet()) {
            String t = names[e.getKey()];
            String sp = ns(t);
            if (skipNoisy && (sp.equals("w") || sp.equals("name"))) continue;
            int c = ids[e.getKey()].length;
            if (c > 0) l.add(new Object[]{t, c, c * (double) weight(t)});
        }
        return finish(l, n);
    }

    private static List<Suggestion> finish(List<Object[]> l, int n) {
        Collections.sort(l, new Comparator<Object[]>() {
            public int compare(Object[] x, Object[] y) {
                int c = Double.compare((Double) y[2], (Double) x[2]);
                return c != 0 ? c : ((String) x[0]).compareTo((String) y[0]);
            }
        });
        List<Suggestion> out = new ArrayList<Suggestion>();
        Map<String, Integer> seen = new HashMap<String, Integer>();
        for (Object[] o : l) {
            String t = (String) o[0], lb = label(t);
            Integer at = seen.get(lb);
            if (at != null) { if (out.get(at).count < (Integer) o[1]) out.set(at, new Suggestion(t, lb, (Integer) o[1])); continue; }      // same words from two sources: the bigger one
            if (out.size() >= n) continue;
            seen.put(lb, out.size());
            out.add(new Suggestion(t, lb, (Integer) o[1]));
        }
        return out;
    }

    /** Tags that start with what is being typed (and the synonym table's tags for it), the most useful first. */
    public List<Suggestion> suggest(String typed, int n) {
        List<String> w = TagLexicon.words(typed);
        if (w.isEmpty()) return topTags(n);
        String p = w.get(w.size() - 1);
        Map<Integer, Float> m = new HashMap<Integer, Float>();
        byKey(p, true, 1f, m);
        String s = TagLexicon.singular(p);
        if (!s.equals(p)) byKey(s, true, 1f, m);
        for (String k : TagLexicon.knownWords())
            if (k.startsWith(p) || k.startsWith(s))
                for (TagLexicon.Alt a : TagLexicon.alternatives(k)) { Integer t = termOf.get(a.term); if (t != null && !m.containsKey(t)) m.put(t, a.weight); }
        List<Suggestion> r = pick(m, n * 3, false);
        // typed words that are exactly a tag come first
        List<Suggestion> first = new ArrayList<Suggestion>(), rest = new ArrayList<Suggestion>();
        for (Suggestion x : r) (x.label.startsWith(p) || x.label.startsWith(s) ? first : rest).add(x);
        first.addAll(rest);
        return first.size() > n ? new ArrayList<Suggestion>(first.subList(0, n)) : first;
    }

    /** The most common tags, for the empty search field: kinds of picture, scenes, things, faces, rule tags (not single words). */
    public List<Suggestion> topTags(int n) {
        List<Object[]> l = new ArrayList<Object[]>();
        Map<String, Integer> perNs = new HashMap<String, Integer>();
        for (int t = 0; t < names.length; t++) {
            String nm = names[t], sp = ns(nm);
            if (sp.equals("w") || sp.equals("name") || nm.equals("cat:photo") || nm.equals("cat:people") || nm.equals("faces:none")) continue;
            l.add(new Object[]{nm, ids[t].length, (double) ids[t].length});
        }
        List<Suggestion> all = finish(l, names.length), out = new ArrayList<Suggestion>();
        int cap = Math.max(3, n / 2);
        for (Suggestion s : all) {
            String sp = ns(s.term);
            Integer c = perNs.get(sp);
            if (c != null && c >= cap) continue;
            perNs.put(sp, c == null ? 1 : c + 1);
            out.add(s);
            if (out.size() >= n) break;
        }
        return out;
    }

    @Override public String toString() { return String.format(Locale.US, "%d pictures, %d tags", pics.length, names.length); }
}
