package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The words people type when they search pictures, and how they reach the tags the analysis stored. Normalises text (lower
 * case, letters and digits only), turns plurals into singulars (dogs to dog, babies to baby, boxes to box), and has a small
 * table of synonyms that bridges the tag sources: the scene network says "pet", Mirage says "dog", and a person types
 * "puppy" (all three find the same pictures). Words for what Mirage names are mostly covered by MirageGroups (concept and group
 * terms in the index) and need no entry here. Nothing here looks at pictures; PictureIndex uses it.
 */
public final class TagLexicon {
    private TagLexicon() {}

    /** One way a typed word can match: an index term ("scene:pet") and how much that source is trusted for the word (0..1). */
    public static final class Alt {
        public final String term;
        public final float weight;
        Alt(String term, float weight) { this.term = term; this.weight = weight; }
    }

    // ------------------------------------------------------------------ normalising
    /** Lower case; every run of anything but letters and digits becomes one space; trimmed. */
    public static String normalize(String s) {
        if (s == null) return "";
        String l = s.toLowerCase(Locale.ROOT);
        StringBuilder b = new StringBuilder(l.length());
        boolean gap = true;
        for (int i = 0; i < l.length(); i++) {
            char c = l.charAt(i);
            if (Character.isLetterOrDigit(c)) { b.append(c); gap = false; }
            else if (!gap) { b.append(' '); gap = true; }
        }
        int n = b.length();
        if (n > 0 && b.charAt(n - 1) == ' ') b.setLength(n - 1);
        return b.toString();
    }

    /** The normalised words of a text (no empty entries). */
    public static List<String> words(String s) {
        List<String> out = new ArrayList<String>();
        String n = normalize(s);
        if (n.isEmpty()) return out;
        int from = 0;
        while (true) {
            int sp = n.indexOf(' ', from);
            if (sp < 0) { out.add(n.substring(from)); break; }
            out.add(n.substring(from, sp));
            from = sp + 1;
        }
        return out;
    }

    private static final Map<String, String> IRREGULAR = new HashMap<String, String>();
    private static final Set<String> KEEP = new HashSet<String>(Arrays.asList(
            "news", "series", "species", "lens", "bus", "gas", "canvas", "iris", "atlas", "bias", "chassis", "always", "this", "his", "its",
            "yes", "plus", "focus", "campus", "cactus", "virus", "bonus", "status", "stadium", "glass", "class", "grass", "dress", "mess",
            "boss", "cross", "moss", "pass", "kiss", "swiss", "chess", "press", "success", "address", "access", "business", "princess"));
    /** Plurals in -ies whose singular ends in -ie, not -y. */
    private static final Set<String> IE = new HashSet<String>(Arrays.asList(
            "movies", "selfies", "cookies", "zombies", "hoodies", "smoothies", "brownies", "veggies", "birdies", "pies", "ties", "lies", "calories"));
    static {
        String[] p = {"people", "person", "men", "man", "women", "woman", "children", "child", "feet", "foot", "teeth", "tooth", "mice", "mouse",
                "geese", "goose", "leaves", "leaf", "knives", "knife", "wolves", "wolf", "shelves", "shelf", "buses", "bus", "gases", "gas",
                "lenses", "lens", "babies", "baby", "wives", "wife", "lives", "life", "halves", "half", "sheep", "sheep", "fish", "fish"};
        for (int i = 0; i < p.length; i += 2) IRREGULAR.put(p[i], p[i + 1]);
    }

    /** The singular of an English word, as far as picture words go: dogs to dog, babies to baby, boxes to box, glass stays glass. */
    public static String singular(String w) {
        if (w == null) return w;
        String irr = IRREGULAR.get(w);
        if (irr != null) return irr;
        if (w.length() <= 3) return w;
        if (KEEP.contains(w)) return w;
        int n = w.length();
        if (w.endsWith("ies")) return IE.contains(w) ? w.substring(0, n - 1) : n > 4 ? w.substring(0, n - 3) + "y" : w.substring(0, n - 1);
        if (w.endsWith("sses") || w.endsWith("shes") || w.endsWith("ches") || w.endsWith("xes")) return w.substring(0, n - 2);
        if (w.endsWith("ss") || w.endsWith("us") || w.endsWith("is")) return w;
        if (w.endsWith("s")) return w.substring(0, n - 1);
        return w;
    }

    private static final Set<String> STOP = new HashSet<String>(Arrays.asList(
            "a", "an", "the", "of", "in", "on", "at", "with", "and", "or", "my", "me", "to", "for", "from", "by", "is", "are", "show", "find",
            "photo", "photos", "picture", "pictures", "pic", "pics", "image", "images", "all", "some", "any", "i", "have"));

    /** Words that say nothing about what a picture shows ("pictures of the dog": "pictures", "of", "the"). */
    public static boolean stopword(String w) { return STOP.contains(w); }

    // ------------------------------------------------------------------ synonyms
    private static final Map<String, List<Alt>> TABLE = new HashMap<String, List<Alt>>();

    private static void add(String term, float weight, String words) {
        for (String w : words.split(" ")) {
            if (w.isEmpty()) continue;
            List<Alt> l = TABLE.get(w);
            if (l == null) { l = new ArrayList<Alt>(); TABLE.put(w, l); }
            l.add(new Alt(term, weight));
        }
    }

    static {
        // the scene network's groups (SceneNet) and the words people use for what is in them
        add("scene:pet", 0.8f, "pet dog cat puppy kitten pup kitty animal doggy cow horse hamster rabbit");
        add("scene:vehicle", 0.8f, "vehicle car bus bike bicycle truck motorcycle motorbike scooter auto van train taxi lorry jeep tractor boat ship cycle");
        add("scene:food", 0.8f, "food meal dish pizza burger dinner lunch breakfast cake fruit sweet dessert snack biryani sandwich coffee tea juice rice "
                + "bread salad pasta noodle curry thali icecream chocolate vegetable restaurant plate");
        add("scene:nature", 0.8f, "nature tree flower mountain river forest garden plant bird leaf lake waterfall beach sea ocean wildlife animal hill "
                + "field grass park butterfly insect fish landscape");
        add("scene:sky", 0.8f, "sky sunset sunrise cloud clouds dusk dawn sun moon");
        add("scene:selfie", 0.9f, "selfie selfies");
        add("scene:document", 0.6f, "document paper page form");
        // other words for what Mirage names, as concepts. Most words need no entry: MirageGroups already gives every name Mirage says a
        // concept (suv is a car) and a group (car is a vehicle, man and woman are people), and the index holds both. These are for
        // words people type that Mirage does not say.
        add("concept:dog", 0.9f, "puppy pup doggy");
        add("concept:cat", 0.9f, "kitten kitty");
        add("concept:bicycle", 0.9f, "cycle");
        add("concept:motorcycle", 0.9f, "motorbike scooter bike");
        add("group:person", 0.9f, "human");
        // people, from the face counts (and Mirage's people)
        add("faces:1+", 0.8f, "people person human man woman boy girl child kid baby face smile friend friends family guy lady");
        add("faces:3+", 0.8f, "group crowd team party gathering");
        add("faces:2", 0.8f, "couple pair duo twosome");
        add("faces:none", 0.6f, "nobody empty");
        // picture categories (PhotoCategory), by the words people use
        add("cat:receipt", 0.9f, "receipt bill invoice");
        add("cat:bill", 0.9f, "bill invoice bills invoices");
        add("cat:document", 0.9f, "document paper notes note page text");
        add("cat:qr", 0.9f, "qr barcode code");
        add("cat:ticket", 0.9f, "ticket pass boarding flight movie");
        add("cat:chat", 0.9f, "chat whatsapp conversation message messages");
        add("cat:payment", 0.9f, "payment upi paytm gpay phonepe transaction paid");
        add("cat:otp", 0.9f, "otp password");
        add("cat:id", 0.9f, "id aadhaar aadhar pan passport licence license");
        add("cat:greeting", 0.9f, "greeting greetings wish wishes forward forwards morning festival");
        add("cat:graphic", 0.9f, "graphic sticker wallpaper meme design drawing");
        add("cat:screenshot", 0.9f, "screenshot screenshots screen");
        add("cat:accidental", 0.9f, "accidental dark mistake covered");
        // rule tags (flags)
        add("flag:screenshot", 0.9f, "screenshot screenshots screen");
        add("flag:duplicate", 0.9f, "duplicate duplicates copy copies same repeat");
        add("flag:sent_copy", 0.7f, "sent copy copies forwarded forward whatsapp");
        add("flag:burst_extra", 0.7f, "burst extra");
        add("flag:blurry", 0.9f, "blurry blur blurred shaky unsharp fuzzy");
        add("flag:favourite", 0.9f, "favourite favorite favourites favorites starred liked fav");
        add("flag:code", 0.7f, "qr barcode code");
        add("style:drawn", 0.8f, "drawing drawn drawings cartoon illustration painting sketch");
        add("style:collage", 0.8f, "collage");
    }

    /** The index terms a (normalised) word may stand for, besides the word itself: the synonym table. Empty for most words. */
    public static List<Alt> alternatives(String word) {
        List<Alt> l = TABLE.get(word);
        if (l == null) { String s = singular(word); if (!s.equals(word)) l = TABLE.get(s); }
        return l == null ? new ArrayList<Alt>() : l;
    }

    /** Every word the synonym table knows, sorted (for suggestions while typing). */
    public static List<String> knownWords() { return new ArrayList<String>(new TreeSet<String>(TABLE.keySet())); }
}
