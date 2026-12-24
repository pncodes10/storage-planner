package com.storageplanner.test;

import com.storageplanner.core.*;
import com.storageplanner.core.Rule.Action;
import com.storageplanner.core.Rule.Condition;
import com.storageplanner.core.Rule.Op;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * The three groups of delete suggestions (which rule ships in which, how you move one, how they are saved), and the
 * protection of people, favourites and ID documents, which no rule can take away.
 */
public final class SurenessTest {
    static int checks, fails;
    static final long NOW = 1792000000000L, DAY = 86400000L;

    static void check(String what, boolean ok) {
        checks++;
        if (!ok) { fails++; System.out.println("FAIL " + what); }
    }

    static FinalPlan.Entry entry(List<FinalPlan.Entry> l, String rel) { for (FinalPlan.Entry e : l) if (e.file.rel.equals(rel)) return e; return null; }

    static List<FinalPlan.Entry> plan(Scanner.Result r, RuleSet rs, Map<String, String> choices) {
        UnitBuilder ub = new UnitBuilder(r, new Estimates(), 34, rs);
        Map<String, Unit> units = new HashMap<String, Unit>();
        for (Unit u : ub.units) units.put(u.id, u);
        return FinalPlan.build(r.files, units, choices, null, null);
    }

    public static void main(String[] args) {
        // ---------------------------------------------------------------- where each rule ships
        Map<String, String> want = new HashMap<String, String>();
        for (String id : ("junk_thumbnails stale_temp app_residue pc_leftover log_file hidden_cache system_update ext_cache expired_status trash old_whatsapp_backup "
                + "exact_duplicate installer_installed sent_copy video_sent_copy accidental_shot empty_file broken_picture").split(" ")) want.put(id, Sureness.SURE);
        for (String id : "otp_screenshot old_payment expired_ticket pdf_expired_ticket pdf_old_receipt pdf_old_code payment_qr_photo".split(" ")) want.put(id, Sureness.CERTAIN);
        for (String id : ("blurry_photo accidental_clip burst_extra old_forward old_greeting old_reference_photo pdf_large_reading pdf_large_old installer_not_installed "
                + "old_ticket_no_date pdf_old_ticket_no_date lost_dir transfer_backup telegram_media old_download").split(" ")) want.put(id, Sureness.JUDGE);
        int deletes = 0;
        for (Rule r : BuiltInRules.all()) if (r.action == Action.DELETE) {
            deletes++;
            check("the group of " + r.id + " is the one of the plan", r.group.equals(want.get(r.id)));
        }
        check("every group of the plan is a rule", deletes == want.size());
        check("a rule of yours starts in Your judgement", Rule.user("x", Action.DELETE).group.equals(Sureness.JUDGE));
        check("names and order", Sureness.label(Sureness.SURE).equals("100% sure") && Sureness.label(Sureness.CERTAIN).equals("Most certain") && Sureness.label(Sureness.JUDGE).equals("Your judgement")
                && Sureness.order(Sureness.SURE) < Sureness.order(Sureness.CERTAIN) && Sureness.order(Sureness.CERTAIN) < Sureness.order(Sureness.JUDGE)
                && Sureness.order(Sureness.JUDGE) < Sureness.order(null) && !Sureness.known("other") && !Sureness.known(null));

        // ---------------------------------------------------------------- moving a rule, saving it
        RuleSet rs = RuleSet.defaults();
        check("nothing about groups is written while none was moved", !rs.toText().contains("\ngroup "));
        rs.find("blurry_photo").group = Sureness.SURE;
        Rule mine = rs.addUser("Old downloads", Action.DELETE).when(Tags.AREA, Op.EQ, "download").when(Tags.AGE_DAYS, Op.GT, "5");
        mine.group = Sureness.CERTAIN;
        RuleSet back = RuleSet.fromText(rs.toText());
        check("saved and loaded: the rule you moved, and your own", back.find("blurry_photo").group.equals(Sureness.SURE) && back.find(mine.id).group.equals(Sureness.CERTAIN)
                && back.find("old_payment").group.equals(Sureness.CERTAIN) && back.toText().equals(rs.toText()) && back.warnings.isEmpty());
        check("a moved rule is changed from the default, and only that one", RuleSet.changed(back.find("blurry_photo")) && !RuleSet.changed(back.find("old_payment")));
        back.reset("blurry_photo");
        check("reset puts its group back", back.find("blurry_photo").group.equals(Sureness.JUDGE) && !RuleSet.changed(back.find("blurry_photo")));
        check("a copy keeps the group", rs.copy().find("blurry_photo").group.equals(Sureness.SURE));
        RuleSet old = RuleSet.fromText("storage-planner-rules 1\n\nrule user_1\nname From 4.6.1\nenabled yes\naction delete\nwhen age_days > 9\nend\n"
                + "\nrule old_payment\nbuiltin yes\nenabled no\nwhen category = payment\nwhen age_days > 30\nend\n"
                + "\nrule user_2\nname Odd\nenabled yes\naction delete\ngroup maybe\nwhen age_days > 9\nend\n");
        check("rules saved before groups existed: your own in Your judgement, built-in ones where they ship", old.find("user_1").group.equals(Sureness.JUDGE)
                && old.find("old_payment").group.equals(Sureness.CERTAIN) && !old.find("old_payment").enabled && old.find("old_payment").when.get(1).value.equals("30")
                && old.find("user_2").group.equals(Sureness.JUDGE) && old.warnings.isEmpty());

        // ---------------------------------------------------------------- the group of a file of the plan
        FileItem dl = RulesTest.file("Download/a.pdf", "download", "pdf", 5000000, 100), tmp = RulesTest.file("Download/b.tmp", "temp", null, 5000, 5);
        FileItem snap = RulesTest.file("Pictures/c.jpg", "pictures", "jpeg", 900000, 5); snap.width = 1000; snap.height = 700;
        FileItem nothing = RulesTest.file("Documents/d.txt", "document", "other", 900, 5);
        Scanner.Result r = RulesTest.scan(dl, tmp, snap, nothing);
        Map<String, String> ch = new HashMap<String, String>();
        List<FinalPlan.Entry> p = plan(r, rs, ch);
        check("a file is in the group of the rule that suggests deleting it", Sureness.CERTAIN.equals(Sureness.of(entry(p, dl.rel))) && Sureness.SURE.equals(Sureness.of(entry(p, tmp.rel))));
        check("make smaller, or nothing: no group", Sureness.of(entry(p, snap.rel)) == null && Sureness.of(entry(p, nothing.rel)) == null);
        ch.put(tmp.rel, FinalPlan.KEEP); ch.put(snap.rel, FinalPlan.DELETE); ch.put(nothing.rel, FinalPlan.DELETE);
        p = plan(r, rs, ch);
        check("the same whatever you choose; a file only you delete is your judgement", Sureness.SURE.equals(Sureness.of(entry(p, tmp.rel))) && Sureness.of(entry(p, snap.rel)) == null
                && Sureness.JUDGE.equals(Sureness.of(entry(p, nothing.rel))));

        // ---------------------------------------------------------------- people, favourites, ID documents: no rule reaches them
        RuleSet all = RuleSet.defaults();
        for (Rule x : all.rules) if (x.action == Action.KEEP || x.action == Action.PROTECT) x.enabled = false;
        all.addUser("Everything", Action.DELETE).when(Tags.SIZE_BYTES, Op.GE, "0");
        all.addUser("All the people", Action.DELETE).when(Tags.MIRAGE_PEOPLE, Op.GE, "1");
        int guarded = 0, copies = 0, files = 0;
        boolean ok = true;
        String bad = "";
        for (int seed = 0; seed < 120; seed++) {
            Random g = new Random(seed);
            Scanner.Result s = RulesEquivalenceTest.scan(g);
            for (FileItem f : s.files) {
                int k = g.nextInt(12); if (PhotoCategory.PEOPLE.equals(f.category)) f.category = PhotoCategory.PHOTO;
                if (k == 0) f.favourite = true;
                else if (k == 1) f.category = PhotoCategory.ID;
                else if (k == 2) { f.mirageVersion = 1; f.mirageStyle = AlgorithmV3.PHOTOGRAPH; f.miragePeople = 1 + g.nextInt(3); }
                else if (k == 3) f.category = PhotoCategory.PEOPLE;
                else if (k == 4) f.v2Category = PhotoCategory.ID;
            }
            UnitBuilder ub = new UnitBuilder(s, new Estimates(), 34, all);
            for (Unit u : ub.units) {
                if (u.file == null) continue;
                files++;
                FileItem f = u.file;
                boolean fav = Boolean.TRUE.equals(f.favourite), id = PhotoCategory.ID.equals(f.category) || PhotoCategory.ID.equals(f.v2Category);
                boolean people = PhotoCategory.PEOPLE.equals(f.category) || f.miragePeople >= 1 && f.mirageVersion > 0 && Tags.IMAGE.equals(Tags.kind(f)) && !AlgorithmV3.DRAWN.equals(f.mirageStyle) && !AlgorithmV3.COLLAGE.equals(f.mirageStyle);
                if (fav || id || people) guarded++;
                for (Option o : u.options) if (o.action.equals("delete")) {
                    boolean same = o.technique.equals(Techniques.DUPLICATES), copy = same || o.technique.equals(Techniques.SENT) || o.technique.equals(Techniques.BURSTS);
                    if (fav || id && !same || people && !copy) { ok = false; bad = f.rel + " " + o.technique; }
                    else if (id || people) copies++;
                }
            }
        }
        check("with every keep and protect rule off and a rule that deletes everything: none of " + guarded + " guarded files is suggested, only " + copies + " copies " + bad, ok && guarded > 500 && copies > 0);
        FileItem drawn = RulesTest.file("WhatsApp/x.jpg", "wa_image", "jpeg", 5000, 5); drawn.mirageVersion = 1; drawn.miragePeople = 2; drawn.mirageStyle = AlgorithmV3.DRAWN;
        check("drawn people are not protected", Protection.of(drawn) == Protection.NONE);
        System.out.println((checks - fails) + "/" + checks + " sureness checks pass (" + files + " files with a unit)");
        if (fails > 0) System.exit(1);
    }
}
