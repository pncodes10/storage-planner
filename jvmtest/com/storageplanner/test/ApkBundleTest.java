package com.storageplanner.test;

import com.storageplanner.core.*;
import com.storageplanner.core.Rule.Op;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Installers: which files are one, which app is in a bundle (.xapk, .apks), and which installers go. The app is on the
 * phone: all of them. It is not: the newest stays, and the one that stays never gets a delete from a built-in rule.
 */
public final class ApkBundleTest {
    static int checks, fails;
    static final long NOW = 1792000000000L, DAY = 86400000L;

    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    // ---------------------------------------------------------------- small zips and Android's binary XML
    static byte[] zip(Object... nameThenBytes) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(o);
        for (int i = 0; i < nameThenBytes.length; i += 2) { z.putNextEntry(new ZipEntry((String) nameThenBytes[i])); z.write((byte[]) nameThenBytes[i + 1]); z.closeEntry(); }
        z.close();
        return o.toByteArray();
    }

    static final class Out {
        final ByteArrayOutputStream b = new ByteArrayOutputStream();
        Out u16(int v) { b.write(v); b.write(v >> 8); return this; }
        Out i32(int v) { u16(v); u16(v >> 16); return this; }
        Out raw(byte[] x) { b.write(x, 0, x.length); return this; }
    }

    /** A binary AndroidManifest.xml with this package and version, its strings in UTF-8 or UTF-16. */
    static byte[] manifest(String pkg, int version, int major, boolean utf8) throws Exception {
        String[] s = {"versionCode", "versionCodeMajor", "package", "manifest", "android", "1.0", pkg};
        Out str = new Out();
        int[] at = new int[s.length];
        for (int i = 0; i < s.length; i++) {
            at[i] = str.b.size();
            if (utf8) { str.b.write(s[i].length()); str.b.write(s[i].length()); str.raw(s[i].getBytes("UTF-8")); str.b.write(0); }
            else str.u16(s[i].length()).raw(s[i].getBytes("UTF-16LE")).u16(0);
        }
        while (str.b.size() % 4 != 0) str.b.write(0);
        Out pool = new Out().u16(1).u16(28).i32(28 + 4 * s.length + str.b.size()).i32(s.length).i32(0).i32(utf8 ? 0x100 : 0).i32(28 + 4 * s.length).i32(0);
        for (int x : at) pool.i32(x);
        pool.raw(str.b.toByteArray());
        Out ids = new Out().u16(0x180).u16(8).i32(16).i32(0x0101021b).i32(0x01010576);
        Out ns = new Out().u16(0x100).u16(16).i32(24).i32(1).i32(-1).i32(4).i32(4);
        Out el = new Out().u16(0x102).u16(16).i32(36 + 3 * 20).i32(1).i32(-1).i32(-1).i32(3).u16(20).u16(20).u16(3).u16(0).u16(0).u16(0);
        el.i32(4).i32(0).i32(-1).u16(8).u16(0x1000).i32(version);
        el.i32(4).i32(1).i32(-1).u16(8).u16(0x1000).i32(major);
        el.i32(-1).i32(2).i32(6).u16(8).u16(0x0300).i32(6);
        byte[] body = new Out().raw(pool.b.toByteArray()).raw(ids.b.toByteArray()).raw(ns.b.toByteArray()).raw(el.b.toByteArray()).b.toByteArray();
        return new Out().u16(3).u16(8).i32(8 + body.length).raw(body).b.toByteArray();
    }

    static byte[] noise(int n, int seed) { byte[] b = new byte[n]; new Random(seed).nextBytes(b); return b; }

    static String info(File dir, byte[] b) throws Exception {
        File f = new File(dir, "x.xapk");
        FileOutputStream o = new FileOutputStream(f);
        try { o.write(b); } finally { o.close(); }
        String[] r = ApkBundle.info(f.getPath());
        return r == null ? null : r[0] + " " + r[1];
    }

    static byte[] json(String s) { return s.getBytes(StandardCharsets.UTF_8); }

    public static void main(String[] args) throws Exception {
        // ---------------------------------------------------------------- names
        boolean yes = true, no = false;
        for (String n : new String[] {"Download/a.apk", "Download/A.APK", "a.xapk", "b.apks", "Download/a (1).apk", "Download/a.apk (1)", "Download/a.xapk(2)", "Download/a.apk.1", "Download/a.xapk.1.1"})
            yes &= ApkBundle.installer(n);
        for (String n : new String[] {"Download/a.zip", "apk", "Download/apk.txt", "Download/a.apk.txt", "Download/apks/a.zip", "Download/a.apk.1234", "a.apkm", null}) no |= ApkBundle.installer(n);
        check("installers by name, also with (1) or .1 behind it", yes && !no);
        check("which of them are bundles", ApkBundle.bundle("a.xapk (1)") && ApkBundle.bundle("a.apks") && !ApkBundle.bundle("a.apk") && !ApkBundle.bundle("a.apk.1"));

        // ---------------------------------------------------------------- what is in a bundle
        File dir = Files.createTempDirectory("bundle").toFile();
        byte[] base = zip("res/a.bin", noise(3000, 1), "AndroidManifest.xml", manifest("com.example.game", 77, 0, true));
        check("an .xapk says it in manifest.json", "com.example.app 1234".equals(info(dir, zip("icon.png", noise(500, 2), "manifest.json", json("{\"xapk_version\":2,\"package_name\":\"com.example.app\",\"name\":\"App\",\"version_code\":\"1234\"}")))));
        check("also with a number", "com.example.app 1234".equals(info(dir, zip("manifest.json", json("{\"package_name\":\"com.example.app\",\"version_code\":1234}")))));
        check("an .apks says it in meta.sai_v2.json", "org.x.y 9".equals(info(dir, zip("meta.sai_v2.json", json("{\"package\":\"org.x.y\",\"version_code\":9}"), "base.apk", base))));
        check("else the main APK's own manifest", "com.example.game 77".equals(info(dir, zip("config.arm64_v8a.apk", noise(9000, 3), "base.apk", base))));
        check("the main APK by another name (not a part)", "com.example.game 77".equals(info(dir, zip("com.example.game.apk", base, "config.en.apk", noise(90000, 3)))));
        check("strings in UTF-16, a big version", ("com.big.one " + ((3L << 32) + 5)).equals(info(dir, zip("base.apk", zip("AndroidManifest.xml", manifest("com.big.one", 5, 3, false))))));
        check("damaged or strange: no answer", info(dir, noise(5000, 4)) == null && info(dir, zip("readme.txt", noise(50, 5))) == null && info(dir, zip("base.apk", noise(5000, 6))) == null
                && info(dir, zip("manifest.json", json("{\"package_name\":\"../../x\",\"version_code\":1}"))) == null && info(dir, zip("manifest.json", json("[1]"))) == null
                && info(dir, zip("base.apk", zip("AndroidManifest.xml", json("<manifest package='com.a.b'/>")))) == null);
        boolean calm = true;
        byte[] m = manifest("com.example.game", 77, 0, true);
        Random rnd = new Random(7);
        for (int i = 0; i < 400; i++) {
            byte[] d = m.clone();
            for (int k = 0; k < 4; k++) d[rnd.nextInt(d.length)] = (byte) rnd.nextInt(256);
            if (i % 3 == 0) d = Arrays.copyOf(d, rnd.nextInt(d.length));
            try { info(dir, zip("base.apk", zip("AndroidManifest.xml", d))); } catch (RuntimeException e) { calm = false; }
        }
        check("400 damaged manifests: no exception", calm);

        // ---------------------------------------------------------------- a scan reads them
        File dev = new File(dir, "phone");
        new File(dev, "meta").mkdirs();
        Files.write(new File(dev, "meta/usagestats.json").toPath(), json("{}"));
        byte[] v1 = zip("manifest.json", json("{\"package_name\":\"com.gone.app\",\"version_code\":\"1\"}"), "base.apk", noise(9000, 8));
        byte[] v2 = zip("manifest.json", json("{\"package_name\":\"com.gone.app\",\"version_code\":\"2\"}"), "base.apk", noise(9000, 9));
        NewRulesTest.put(dev, "Download/gone_1.xapk", v1, 5); NewRulesTest.put(dev, "Download/gone_2.xapk", v2, 400); NewRulesTest.put(dev, "Documents/gone_2.xapk.1", v2, 3);
        NewRulesTest.put(dev, "Download/other.apks", noise(9000, 10), 400);
        Scanner.Result r = Scanner.scan(new JvmPlatform(dev.getPath()), NewRulesTest.QUIET);
        UnitBuilder ub = new UnitBuilder(r, new Estimates(), 34);
        check("bundles are installers, with app and version", "com.gone.app".equals(NewRulesTest.item(r, "Download/gone_2.xapk").apkPackage) && NewRulesTest.item(r, "Documents/gone_2.xapk.1").apkVersion == 2
                && Tags.APK.equals(Tags.kind(NewRulesTest.item(r, "Documents/gone_2.xapk.1"))) && NewRulesTest.item(r, "Download/other.apks").apkPackage == null);
        check("the older version goes, an exact copy goes, one stays", Techniques.INSTALLER_EXTRAS.equals(NewRulesTest.reason(ub, "Download/gone_1.xapk"))
                && Techniques.DUPLICATES.equals(NewRulesTest.reason(ub, "Download/gone_2.xapk")) && NewRulesTest.reason(ub, "Documents/gone_2.xapk.1") == null);
        String why = null;
        for (Unit u : ub.units) if (u.id.equals("Download/gone_1.xapk")) why = u.options.get(0).why;
        check("the reason names the one that stays", why != null && why.endsWith("stays: Documents/gone_2.xapk.1"));

        // ---------------------------------------------------------------- which one stays
        List<FileItem> l = new ArrayList<FileItem>();
        FileItem a5 = apk("Download/a5.apk", "download", "com.a", 5, 300), a7 = apk("Download/a7.apk", "download", "com.a", 7, 400), a7b = apk("Documents/a7b.apk", "document", "com.a", 7, 300);
        FileItem a9t = apk("Telegram/a9.apk", "telegram_media", "com.a", 9, 1), a9x = apk(".trash/a9.apk", "trash", "com.a", 9, 1), a9s = apk("Backup/a9.apk", "transfer_backup", "com.a", 9, 1);
        FileItem b1 = apk("Download/b1.apk", "download", "com.b", 1, 900);
        FileItem here1 = apk("Download/h1.apk", "download", "com.here", 1, 1), here9 = apk("Download/h9.apk", "download", "com.here", 9, 1), here9c = apk("Documents/h9.apk", "document", "com.here", 9, 1);
        here9.sha256 = here9c.sha256 = "same";
        l.addAll(Arrays.asList(a5, a7, a7b, a9t, a9x, a9s, b1, here1, here9, here9c));
        Scanner.Result s = RulesTest.scan(l.toArray(new FileItem[0]));
        AppItem app = new AppItem("com.here", "Here"); app.versionCode = 5;
        s.apps.add(app);
        ub = new UnitBuilder(s, new Estimates(), 34);
        check("not installed: the highest version stays, then the newest file; never one in the trash, Telegram's or a transfer folder", ub.det.installerKept.contains(a7b.rel)
                && Techniques.INSTALLER_EXTRAS.equals(NewRulesTest.reason(ub, a5.rel)) && Techniques.INSTALLER_EXTRAS.equals(NewRulesTest.reason(ub, a7.rel)) && NewRulesTest.reason(ub, a7b.rel) == null);
        check("the only installer stays, however old", NewRulesTest.reason(ub, b1.rel) == null);
        check("installed: every loose installer goes, older or newer, copy or not", Techniques.INSTALLED_APK.equals(NewRulesTest.reason(ub, here1.rel)) && Techniques.INSTALLED_APK.equals(NewRulesTest.reason(ub, here9.rel))
                && Techniques.INSTALLED_APK.equals(NewRulesTest.reason(ub, here9c.rel)));

        // ---------------------------------------------------------------- on random phones: the one that stays has no delete, and one is there for each app
        boolean clean = true, one = true;
        int kept = 0;
        for (int seed = 0; seed < 400; seed++) {
            Scanner.Result x = RulesEquivalenceTest.scan(new Random(seed));
            UnitBuilder u = new UnitBuilder(x, new Estimates(), 34);
            Map<String, String> goes = new HashMap<String, String>();
            for (Unit unit : u.units) for (Option o : unit.options) if (o.action.equals("delete")) goes.put(unit.id, o.technique);
            for (String k : u.det.installerKept) { kept++; if (goes.containsKey(k)) { clean = false; System.out.println("  " + seed + " " + k + ": " + goes.get(k)); } }
            Map<String, Integer> stay = new HashMap<String, Integer>();
            for (Map.Entry<String, String> e : u.det.installerExtraOf.entrySet()) one &= u.det.installerKept.contains(e.getValue()) && !u.det.installerExtraOf.containsKey(e.getValue()) && !u.det.duplicateOf.containsKey(e.getKey());
        }
        check("400 random phones: none of the " + kept + " installers that stay has a delete", clean && kept > 300);
        check("and every extra points at one that stays", one);

        // ---------------------------------------------------------------- rules saved by 4.6.1
        String old = "storage-planner-rules 1\n\nrule installer_not_installed\nbuiltin yes\nenabled yes\nwhen installer_not_installed is yes\nend\n"
                + "\nrule old_download\nbuiltin yes\nenabled yes\nwhen area = download\nwhen age_days > 365\nwhen size_bytes >= 1000000\nend\n";
        RuleSet rs = RuleSet.fromText(old);
        check("saved conditions of 4.6.1 become today's: the last installer stays", RuleText.conditions(rs.find("installer_not_installed")).contains("extra installer") && !RuleSet.changed(rs.find("installer_not_installed")));
        check("with the number you changed", rs.find("old_download").when.size() == 4 && rs.find("old_download").when.get(1).value.equals("365") && rs.find("old_download").when.get(3).tag.equals(Tags.INSTALLER_KEPT)
                && RuleSet.changed(rs.find("old_download")) && rs.warnings.isEmpty());
        check("and the last installer of a missing app stays with it", NewRulesTest.reason(new UnitBuilder(s, new Estimates(), 34, rs), b1.rel) == null);
        System.out.println("ApkBundleTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }

    static FileItem apk(String rel, String area, String pkg, long version, double age) {
        FileItem f = RulesTest.file(rel, area, "zip", 5000000, age);
        f.apkPackage = pkg; f.apkVersion = version;
        return f;
    }
}
