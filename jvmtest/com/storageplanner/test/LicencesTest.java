package com.storageplanner.test;

import com.storageplanner.core.Licences;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Every licence the page lists exists in assets, the app's copy is the root LICENSE, and nothing in the list is empty. Run from the repository root. */
public class LicencesTest {
    static int fails = 0;
    static void check(boolean ok, String what) { if (!ok) { fails++; System.out.println("FAIL " + what); } }

    public static void main(String[] a) throws Exception {
        File assets = new File("app/src/main/assets");
        check(assets.isDirectory(), "run from the repository root");
        for (String p : Licences.allFiles()) {
            File f = new File(assets, p);
            check(f.isFile() && f.length() > 500, "licence file exists and has text: " + p);
        }
        byte[] root = Files.readAllBytes(new File("LICENSE").toPath());
        byte[] app = Files.readAllBytes(new File(assets, Licences.APP_LICENCE_FILE).toPath());
        check(Arrays.equals(root, app), "assets/" + Licences.APP_LICENCE_FILE + " is identical to the root LICENSE");
        String text = new String(root, "UTF-8");
        check(text.startsWith("MIT License") && text.contains("Copyright (c) 2026 pncodes10") && !text.contains("@"), "root LICENSE is MIT, no email");
        // ZXing's licence and notice are copies of the ones next to the source
        File zx = new File("app/src/main/java/com/google/zxing");
        check(Arrays.equals(Files.readAllBytes(new File(zx, "LICENSE").toPath()), Files.readAllBytes(new File(assets, "licences/LICENSE-zxing.txt").toPath())), "ZXing LICENSE copy");
        check(Arrays.equals(Files.readAllBytes(new File(zx, "NOTICE").toPath()), Files.readAllBytes(new File(assets, "licences/NOTICE-zxing.txt").toPath())), "ZXing NOTICE copy");
        Set<String> ids = new HashSet<String>();
        for (Licences.Entry e : Licences.thirdParty()) {
            check(ids.add(e.id), "unique id " + e.id);
            check(!e.name.isEmpty() && !e.use.isEmpty() && !e.licence.isEmpty() && !e.copyright.isEmpty() && e.url.startsWith("https://") && e.files.length > 0, "complete entry " + e.id);
            check(Licences.find(e.id) == e, "find " + e.id);
        }
        check(Licences.find("app") == Licences.APP && Licences.find("nope") == null, "find app / unknown");
        // every licence file in the assets folders is reachable from the page
        for (String dir : new String[] {"mirage", "scene", "ocr", "faces", "licences"}) {
            for (File f : new File(assets, dir).listFiles()) {
                if (f.getName().startsWith("LICENSE") || f.getName().startsWith("NOTICE"))
                    check(Licences.allFiles().contains(dir + "/" + f.getName()), "licence file not listed on the page: " + dir + "/" + f.getName());
            }
        }
        System.out.println(fails == 0 ? "LicencesTest OK (" + (Licences.thirdParty().size() + 1) + " entries, " + Licences.allFiles().size() + " files)" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
