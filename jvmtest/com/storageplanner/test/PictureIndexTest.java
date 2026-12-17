package com.storageplanner.test;

import com.storageplanner.core.*;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Random;

/** Searching pictures by tag (core/PictureIndex): invented pictures with known tags, and 100,000 of them for speed. */
public final class PictureIndexTest {
    static int checks, fails;
    static final long NOW = 1795000000000L, DAY = 86400000L;

    static void check(String what, boolean ok) {
        checks++;
        if (!ok) { fails++; System.out.println("FAIL " + what); }
    }

    static int n;

    static FileItem pic(String name, String category, long ageDays, long size) {
        n++;
        FileItem f = new FileItem("DCIM/Camera/" + name, "/sd/DCIM/Camera/" + name, size, NOW - ageDays * DAY);
        f.area = "camera"; f.type = "jpeg"; f.width = 4000; f.height = 3000; f.category = category; f.sortVersion = 7; f.faces = 0;
        return f;
    }

    static FileItem mirage(FileItem f, String objects, float[] scores, String scene, String style, int people) {
        f.mirageVersion = AlgorithmV3.VERSION; f.mirageObjects = objects; f.mirageScores = scores; f.mirageScene = scene; f.mirageStyle = style; f.miragePeople = people;
        return f;
    }

    static boolean has(List<FileItem> l, FileItem f) { return l.contains(f); }

    static List<FileItem> find(PictureIndex ix, String text) { return ix.search(PictureQuery.parse(text)); }

    public static void main(String[] args) {
        FileItem dogMirage = mirage(pic("PXL_dog.jpg", PhotoCategory.PHOTO, 3, 3000000), "dog, tree, traffic light", new float[]{0.9f, 0.5f, 0.4f}, "setting outdoor; lighting day", "photograph", 0);
        FileItem dogUnscored = mirage(pic("PXL_dog2.jpg", PhotoCategory.PHOTO, 4, 3000000), "dog", null, "", "photograph", 0);
        FileItem petScene = pic("PXL_pet.jpg", PhotoCategory.PHOTO, 5, 3000000); petScene.scene = new float[]{0.05f, 0.1f, 0.7f, 0.05f, 0.1f}; petScene.sceneVersion = 1;
        FileItem car = pic("PXL_car.jpg", PhotoCategory.PHOTO, 6, 2500000); car.scene = new float[]{0.0f, 0.1f, 0.0f, 0.8f, 0.0f}; car.sceneVersion = 1;
        FileItem scarf = mirage(pic("PXL_scarf.jpg", PhotoCategory.PHOTO, 7, 2000000), "scarf, person", new float[]{0.8f, 0.9f}, "", "photograph", 1);
        FileItem card = mirage(pic("PXL_card.jpg", PhotoCategory.PHOTO, 8, 2000000), "card", new float[]{0.6f}, "", "photograph", 0);
        FileItem receipt = pic("Screenshot_2026-01-01-swiggy.jpg", PhotoCategory.RECEIPT, 40, 300000); receipt.area = "screenshot"; receipt.text = "swiggy order total 450 paid via upi";
        FileItem chat = pic("Screenshot_chat.jpg", PhotoCategory.CHAT, 400, 200000); chat.area = "screenshot"; chat.text = "hi dog walk at 5 pm? receipts later";
        FileItem selfie = pic("PXL_me.jpg", PhotoCategory.PEOPLE, 2, 3500000); selfie.faces = 1; selfie.faceSize = 0.2f; selfie.sceneVersion = 1;
        FileItem group = pic("PXL_party.jpg", PhotoCategory.PEOPLE, 20, 4000000); group.faces = 5;
        FileItem blurry = pic("PXL_blur.jpg", PhotoCategory.PHOTO, 90, 1000000);
        FileItem dupe = pic("PXL_dup.jpg", PhotoCategory.PHOTO, 91, 1000000);
        FileItem fav = pic("PXL_fav.jpg", PhotoCategory.PHOTO, 10, 3100000); fav.favourite = true;
        FileItem pending = pic("PXL_new.jpg", null, 1, 3000000);                       // not analysed yet
        FileItem pendingFlag = pic("PXL_new2.jpg", PhotoCategory.PHOTO, 1, 3000000); pendingFlag.pending = true;
        FileItem video = pic("VID_1.mp4", PhotoCategory.PHOTO, 1, 30000000); video.type = "mp4"; video.mirageVersion = 0;
        FileItem other = pic("PXL_other.jpg", PhotoCategory.PHOTO, 15, 3000000); other.area = "app_cache"; other.category = null;
        List<FileItem> all = new ArrayList<FileItem>();
        for (FileItem f : new FileItem[]{dogMirage, dogUnscored, petScene, car, scarf, card, receipt, chat, selfie, group, blurry, dupe, fav, pending, pendingFlag, video, other}) all.add(f);
        final FileItem fBlurry = blurry, fDupe = dupe;
        PictureIndex.Flags flags = new PictureIndex.Flags() {
            public void flags(FileItem f, Collection<String> out) {
                if (f == fBlurry) out.add("blurry");
                if (f == fDupe) out.add("duplicate");
                if (PhotoCategory.isScreenshot(f)) out.add("screenshot");
                if (Boolean.TRUE.equals(f.favourite)) out.add("favourite");
            }
        };
        PictureIndex ix = PictureIndex.build(all, flags);
        PictureIndex.Coverage cov = ix.coverage();
        System.out.println(ix + " | " + cov.analysed + " of " + cov.total + ", Mirage " + cov.mirage);

        // ---- what is in, coverage
        check("only analysed pictures are searched (not pending, not videos, not unsorted)", ix.size() == 13 && !has(find(ix, "new"), pending));
        check("coverage: analysed of all sortable pictures", cov.analysed == 13 && cov.total == 15 && cov.pending() == 2);
        check("coverage: Mirage looked at 4", cov.mirage == 4);

        // ---- words, lexicon
        List<FileItem> dog = find(ix, "dog");
        check("dog: Mirage's dogs and the scene network's pet (and the chat that says dog)", has(dog, dogMirage) && has(dog, dogUnscored) && has(dog, petScene) && has(dog, chat));
        check("dog: not a car or a scarf", !has(dog, car) && !has(dog, scarf));
        check("dog: Mirage with a score 0.9 ranks before the unscored one, before the word in a chat and the scene network's guess",
                dog.indexOf(dogMirage) < dog.indexOf(dogUnscored) && dog.indexOf(dogUnscored) < dog.indexOf(chat) && dog.indexOf(chat) < dog.indexOf(petScene));
        check("plural dogs finds the same", find(ix, "dogs").equals(dog));
        check("filler words are dropped", find(ix, "pictures of the dog").equals(dog));
        check("puppy is a pet", has(find(ix, "puppy"), petScene) && has(find(ix, "puppy"), dogMirage));
        check("car: the vehicle scene and Mirage's card? no, a whole word only when finished", has(find(ix, "car "), car) && !has(find(ix, "car "), card));
        List<FileItem> carTyped = find(ix, "car");
        check("car typed (still typing): car and card, not scarf", has(carTyped, car) && has(carTyped, card) && !has(carTyped, scarf));
        check("scarf is found by its own name", has(find(ix, "scarf"), scarf) && find(ix, "scarf").size() == 1);
        check("people: faces and Mirage's people", has(find(ix, "people"), selfie) && has(find(ix, "people"), group) && has(find(ix, "people"), scarf) && !has(find(ix, "people"), dogMirage));
        check("group: three or more faces", find(ix, "group").size() == 1 && has(find(ix, "group"), group));
        check("selfie: from the face size", has(find(ix, "selfie"), selfie) && find(ix, "selfie").size() == 1);
        check("text: swiggy (words read in the picture)", has(find(ix, "swiggy"), receipt) && find(ix, "swiggy").size() == 1);
        check("receipt finds the receipt category and a word receipts in a chat", has(find(ix, "receipt"), receipt) && has(find(ix, "receipts"), receipt));
        check("two words are ANDed", find(ix, "swiggy upi").size() == 1 && find(ix, "swiggy dog").isEmpty());
        check("dog tree: Mirage's tree and dog", find(ix, "dog tree ").equals(java.util.Collections.singletonList(dogMirage)));
        check("a phrase's later word: light finds traffic light", has(find(ix, "light "), dogMirage));
        check("blurry and duplicate: rule tags", find(ix, "blurry").equals(java.util.Collections.singletonList(blurry)) && has(find(ix, "duplicate"), dupe));
        check("favourite", find(ix, "favourite").equals(java.util.Collections.singletonList(fav)));
        check("screenshot: the file's screenshot tag", has(find(ix, "screenshot"), receipt) && has(find(ix, "screenshot"), chat));
        check("file name words", has(find(ix, "party"), group) && find(ix, "pxl").isEmpty());
        check("numbers read in a picture", has(find(ix, "450"), receipt));
        check("unknown word: nothing", find(ix, "zebra").isEmpty() && find(ix, "dog zebra").isEmpty());
        check("case and signs do not matter", find(ix, "  DOG!! ").equals(dog));
        check("a single letter being typed is not a search yet", find(ix, "dog t").size() == dog.size());

        // ---- chips
        PictureQuery chip = new PictureQuery().withTerm("obj:dog");
        check("chip obj:dog", ix.search(chip).size() == 2 && ix.count("obj:dog") == 2 && ix.count("obj:cat") == 0);
        check("chip and words together", ix.search(new PictureQuery().withTerm("obj:dog").setText("tree ")).equals(java.util.Collections.singletonList(dogMirage)));
        check("a chip for a tag that is gone: nothing", ix.search(new PictureQuery().withTerm("obj:unicorn")).isEmpty());

        // ---- filters
        PictureQuery recent = PictureQuery.parse("dog").dates(NOW - 3 * DAY - 1, Long.MAX_VALUE);
        check("date filter: dogs of the last three days", ix.search(recent).size() == 1 && has(ix.search(recent), dogMirage));
        PictureQuery big = PictureQuery.parse("dog").sizes(3000001, Long.MAX_VALUE);
        check("size filter", ix.search(big).isEmpty() && ix.search(PictureQuery.parse("dog").sizes(0, 250000)).size() == 1);
        check("limits alone list every analysed picture, newest first", ix.search(new PictureQuery().dates(0, Long.MAX_VALUE)).size() == 13
                && ix.search(new PictureQuery()).get(0) == selfie);
        check("a query with nothing in it has no text", !new PictureQuery().hasText() && !PictureQuery.parse("the pictures of").hasText() && PictureQuery.parse("dog").hasText());

        // ---- suggestions
        List<PictureIndex.Suggestion> s = ix.suggest("do", 8);
        check("suggest do: dog first, with its count", !s.isEmpty() && s.get(0).label.equals("dog") && s.get(0).count == 2);
        List<PictureIndex.Suggestion> sc = ix.suggest("puppy", 5);
        check("suggest puppy: the table's tags that exist (dog as a concept, the pet scene)", terms(sc).contains("concept:dog") && terms(sc).contains("scene:pet") && sc.get(0).term.equals("concept:dog"));
        check("suggest car: car, card (not scarf)", labels(ix.suggest("car", 8)).contains("card") && labels(ix.suggest("car", 8)).contains("car") && !labels(ix.suggest("car", 8)).contains("scarf"));
        List<PictureIndex.Suggestion> top = ix.topTags(10);
        check("top tags for an empty field: tags that exist, biggest first, no single words", !top.isEmpty() && top.get(0).count >= top.get(top.size() - 1).count
                && !labels(top).contains("swiggy") && !labels(top).contains("pxl") && !labels(top).contains("people photo"));
        boolean exist = true; for (PictureIndex.Suggestion x : top) exist &= ix.count(x.term) == x.count && x.count > 0;
        check("every offered tag exists with its count", exist);
        check("labels", PictureIndex.label("obj:traffic light").equals("traffic light") && PictureIndex.label("faces:1+").equals("people") && PictureIndex.label("cat:qr").equals("QR code"));
        check("suggestions never repeat the same words", noRepeats(ix.suggest("s", 20)) && noRepeats(top));

        // ---- an empty index
        PictureIndex none = PictureIndex.build(new ArrayList<FileItem>(), null);
        check("empty index: nothing, no crash", none.size() == 0 && none.search(PictureQuery.parse("dog")).isEmpty() && none.topTags(5).isEmpty() && none.suggest("d", 5).isEmpty() && none.coverage().total == 0);

        // ---- 100,000 pictures
        speed();

        System.out.println("PictureIndexTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }

    static boolean noRepeats(List<PictureIndex.Suggestion> l) {
        java.util.Set<String> seen = new java.util.HashSet<String>();
        for (PictureIndex.Suggestion x : l) if (!seen.add(x.label)) return false;
        return true;
    }

    static List<String> terms(List<PictureIndex.Suggestion> l) { List<String> o = new ArrayList<String>(); for (PictureIndex.Suggestion x : l) o.add(x.term); return o; }

    static List<String> labels(List<PictureIndex.Suggestion> l) { List<String> o = new ArrayList<String>(); for (PictureIndex.Suggestion x : l) o.add(x.label); return o; }

    static void speed() {
        Random r = new Random(5);
        String[] cats = PhotoCategory.ALL;
        String[] things = {"dog", "cat", "car", "tree", "person", "chair", "bottle", "phone", "laptop", "building", "flower", "bird", "cup", "book", "bench", "bag", "sign", "traffic light", "boat", "horse"};
        String[] words = new String[6000];
        for (int i = 0; i < words.length; i++) { StringBuilder b = new StringBuilder(); int len = 3 + r.nextInt(7); for (int k = 0; k < len; k++) b.append((char) ('a' + r.nextInt(26))); words[i] = b.toString(); }
        words[0] = "swiggy"; words[1] = "invoice"; words[2] = "scarf";
        int N = 100000;
        List<FileItem> files = new ArrayList<FileItem>(N);
        for (int i = 0; i < N; i++) {
            FileItem f = new FileItem("DCIM/Camera/IMG_" + i + ".jpg", "/sd/" + i, 500000 + r.nextInt(5000000), NOW - r.nextInt(3000) * DAY);
            f.area = "camera"; f.type = "jpeg"; f.category = cats[r.nextInt(cats.length)]; f.faces = r.nextInt(4) - 1;
            if (r.nextInt(3) == 0) {
                StringBuilder t = new StringBuilder();
                int nw = 5 + r.nextInt(40);
                for (int k = 0; k < nw; k++) t.append(words[(int) (Math.abs(r.nextGaussian()) * 1200) % words.length]).append(' ');
                f.text = t.toString();
            }
            if (r.nextInt(2) == 0) { f.scene = new float[]{r.nextFloat() * 0.3f, r.nextFloat() * 0.6f, r.nextFloat() * 0.6f, r.nextFloat() * 0.6f, 0.1f}; f.sceneVersion = 1; }
            if (r.nextInt(2) == 0) {
                f.mirageVersion = AlgorithmV3.VERSION; f.miragePeople = r.nextInt(3);
                int k = 1 + r.nextInt(4); StringBuilder o = new StringBuilder(); float[] sc = new float[k];
                for (int j = 0; j < k; j++) { o.append(j > 0 ? ", " : "").append(things[r.nextInt(things.length)]); sc[j] = 0.3f + r.nextFloat() * 0.7f; }
                f.mirageObjects = o.toString(); f.mirageScores = sc; f.mirageScene = "setting outdoor; lighting day"; f.mirageStyle = "photograph";
            }
            files.add(f);
        }
        long t0 = System.nanoTime();
        PictureIndex ix = PictureIndex.build(files, null);
        long t1 = System.nanoTime();
        int hits = 0;
        String[] queries = {"dog", "car tree", "swiggy", "inv", "person bench", "invoice scarf", "traffic li", "pet", "people", "zzzz", "do", "b"};
        for (String q : queries) hits += ix.search(PictureQuery.parse(q)).size();
        for (String q : new String[]{"d", "do", "dog", "sw", "inv", "tr", ""}) ix.suggest(q, 8);
        ix.topTags(12);
        long t2 = System.nanoTime();
        System.out.println(String.format("100,000 pictures: build %d ms, %d queries + suggestions %d ms (%d hits), %s", (t1 - t0) / 1000000, queries.length, (t2 - t1) / 1000000, hits, ix));
        check("100k pictures: index built and 12 searches done in under 2 s together", (t2 - t0) / 1000000 < 2000);
        check("100k pictures: every picture is in", ix.size() == N && ix.coverage().analysed == N);
        check("100k pictures: results are real", ix.search(PictureQuery.parse("dog")).size() > 1000 && ix.search(PictureQuery.parse("zzzz")).isEmpty());
        // a search over a frozen index is only reads: same answer twice
        check("100k pictures: same query, same order", ix.search(PictureQuery.parse("car tree")).equals(ix.search(PictureQuery.parse("car tree"))));
    }
}
