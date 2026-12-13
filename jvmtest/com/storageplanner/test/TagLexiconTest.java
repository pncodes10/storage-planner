package com.storageplanner.test;

import com.storageplanner.core.TagLexicon;

import java.util.List;

/** Search words: normalising, plurals, filler words and the synonyms that bridge the tag sources. */
public final class TagLexiconTest {
    static int checks, fails;

    static void check(String what, boolean ok) {
        checks++;
        if (!ok) { fails++; System.out.println("FAIL " + what); }
    }

    static boolean has(String word, String term) {
        for (TagLexicon.Alt a : TagLexicon.alternatives(word)) if (a.term.equals(term)) return true;
        return false;
    }

    public static void main(String[] args) {
        check("normalise: case and signs", TagLexicon.normalize("  Dogs!!  ").equals("dogs"));
        check("normalise: inner runs of signs", TagLexicon.normalize("Boarding-pass_#12/AB").equals("boarding pass 12 ab"));
        check("normalise: null and empty", TagLexicon.normalize(null).isEmpty() && TagLexicon.normalize("  ...  ").isEmpty());
        List<String> w = TagLexicon.words("Pictures of the DOG, at the beach");
        check("words splits", w.size() == 7 && w.get(2).equals("the") && w.get(3).equals("dog"));
        check("filler words", TagLexicon.stopword("pictures") && TagLexicon.stopword("of") && !TagLexicon.stopword("dog") && !TagLexicon.stopword("car"));

        String[][] sing = {{"dogs", "dog"}, {"cats", "cat"}, {"babies", "baby"}, {"puppies", "puppy"}, {"boxes", "box"}, {"watches", "watch"},
                {"dishes", "dish"}, {"glasses", "glass"}, {"glass", "glass"}, {"bus", "bus"}, {"buses", "bus"}, {"cars", "car"}, {"car", "car"},
                {"people", "person"}, {"men", "man"}, {"women", "woman"}, {"children", "child"}, {"leaves", "leaf"}, {"movies", "movie"},
                {"selfies", "selfie"}, {"cookies", "cookie"}, {"news", "news"}, {"lens", "lens"}, {"gas", "gas"}, {"is", "is"}, {"receipts", "receipt"},
                {"status", "status"}, {"canvas", "canvas"}, {"photos", "photo"}, {"parties", "party"}, {"flowers", "flower"}};
        for (String[] p : sing) check("singular " + p[0] + " = " + p[1] + " (got " + TagLexicon.singular(p[0]) + ")", TagLexicon.singular(p[0]).equals(p[1]));

        check("dog reaches the pet scene", has("dog", "scene:pet") && has("puppy", "scene:pet") && has("cat", "scene:pet"));
        check("plural dogs reaches it too", has("dogs", "scene:pet"));
        check("cars, bus, bike: vehicle", has("car", "scene:vehicle") && has("bus", "scene:vehicle") && has("bike", "scene:vehicle") && has("cars", "scene:vehicle"));
        check("food words", has("pizza", "scene:food") && has("food", "scene:food") && has("dinner", "scene:food"));
        check("selfie", has("selfie", "scene:selfie") && has("selfies", "scene:selfie"));
        check("people and person: faces", has("people", "faces:1+") && has("person", "faces:1+") && has("group", "faces:3+") && has("couple", "faces:2"));
        check("receipt: category", has("receipt", "cat:receipt") && has("receipts", "cat:receipt") && has("invoice", "cat:bill"));
        check("blurry, duplicate, favourite: rule tags", has("blurry", "flag:blurry") && has("duplicates", "flag:duplicate") && has("favorite", "flag:favourite"));
        check("an unknown word has no synonyms", TagLexicon.alternatives("zebrafish").isEmpty() && TagLexicon.alternatives("").isEmpty());
        boolean ok = true;
        for (String k : TagLexicon.knownWords()) for (TagLexicon.Alt a : TagLexicon.alternatives(k))
            ok &= a.weight > 0 && a.weight <= 1 && a.term.indexOf(':') > 0 && TagLexicon.normalize(k).equals(k);
        check("the table is well formed (" + TagLexicon.knownWords().size() + " words)", ok);

        System.out.println("TagLexiconTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }
}
