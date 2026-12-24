package com.storageplanner.test;

import com.storageplanner.core.*;

import java.util.Collection;
import java.util.List;

/** The grouped tags shown for one picture (core/PictureTags). */
public final class PictureTagsTest {
    static int checks, fails;
    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    static FileItem pic(String name, String category) {
        FileItem f = new FileItem("DCIM/Camera/" + name, "/sd/DCIM/Camera/" + name, 3000000, 1795000000000L);
        f.area = "camera"; f.type = "jpeg"; f.width = 4000; f.height = 3000; f.category = category; f.sortVersion = 7; f.faces = 0;
        return f;
    }


    static PictureTags.Group g(List<PictureTags.Group> l, String title) { for (PictureTags.Group x : l) if (x.title.equals(title)) return x; return null; }

    public static void main(String[] args) {
        PictureIndex.Flags flags = new PictureIndex.Flags() {
            public void flags(FileItem f, Collection<String> out) { out.add("duplicate"); }
        };
        FileItem f = pic("PXL_dog.jpg", PhotoCategory.PHOTO);
        f.mirageVersion = AlgorithmV3.VERSION; f.mirageObjects = "dog, tree"; f.mirageScores = new float[]{0.9f, 0.5f};
        f.mirageScene = "setting outdoor"; f.mirageStyle = "photograph"; f.miragePeople = 0; f.faces = 2; f.smiling = 1;
        f.text = "hello world";
        PictureQuery q = PictureQuery.parse("dog");
        List<PictureTags.Group> l = PictureTags.of(f, null, flags, q);
        PictureTags.Group m = g(l, "Seen by Mirage");
        check("mirage dog with score", m.find("dog") != null && m.find("dog").detail.equals("90%") && "obj:dog".equals(m.find("dog").term));
        check("dog matched by search", m.find("dog").matched && !m.find("tree").matched);
        check("faces counted", g(l, "People").find("2 faces") != null && g(l, "People").find("1 smiling") != null);
        check("text shown", g(l, "Text and codes").items.get(0).label.equals("hello world"));
        PictureTags.Group ix = g(l, "Search terms");
        check("index lists obj:dog matched", ix.find("dog") != null && ix.find("dog").matched);
        check("index lists flag", ix.find("duplicate") != null && !ix.find("duplicate").matched);
        check("matched count", PictureTags.matched(l) >= 1);
        check("partial word matches", PictureTags.matches("obj:dog", PictureQuery.parse("do")));
        check("tag chip matches by term", PictureTags.matches("obj:dog", new PictureQuery().withTerm("obj:dog")));
        check("other word no match", !PictureTags.matches("obj:dog", PictureQuery.parse("cat ")));
        check("no query no match", !PictureTags.matches("obj:dog", null));

        // long text is shortened with the whole text kept
        FileItem lt = pic("a.jpg", PhotoCategory.DOCUMENT);
        StringBuilder b = new StringBuilder(); for (int i = 0; i < 100; i++) b.append("word").append(i).append(' ');
        lt.text = b.toString();
        PictureTags.Item it = g(PictureTags.of(lt, null, null, null), "Text and codes").items.get(0);
        check("long text shortened", it.label.length() <= PictureTags.TEXT_SHORT + 1 && it.full != null && it.full.length() > 300);

        // not tagged by Mirage
        FileItem plain = pic("b.jpg", PhotoCategory.PHOTO);
        List<PictureTags.Group> pl = PictureTags.of(plain, null, null, null);
        check("mirage not yet", g(pl, "Seen by Mirage").items.get(0).label.contains("not tagged"));

        // ID document: no text
        FileItem idp = pic("id.jpg", PhotoCategory.ID);
        idp.text = "secret number 1234";
        List<PictureTags.Group> il = PictureTags.of(idp, null, null, null);
        check("id text hidden", g(il, "Text and codes").items.get(0).label.contains("never kept") && g(il, "Search terms").find("secret") == null);

        // not analysed
        FileItem raw = pic("c.jpg", null);
        List<PictureTags.Group> rl = PictureTags.of(raw, null, null, null);
        check("unanalysed has no terms", g(rl, "Search terms").items.get(0).label.contains("Not in the search"));

        System.out.println(checks + " checks, " + fails + " failures");
        if (fails > 0) System.exit(1);
    }
}
