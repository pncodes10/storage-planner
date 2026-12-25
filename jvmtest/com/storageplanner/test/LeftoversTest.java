package com.storageplanner.test;

import com.storageplanner.tools.CopyPaths;
import com.storageplanner.tools.Leftovers;

import java.io.File;
import java.nio.file.Files;

/** What tools/Leftovers may remove, and everything it must leave alone. */
public class LeftoversTest {
    static int n;
    static void ok(String what, boolean b) { n++; if (!b) throw new AssertionError(what); }
    static File file(File f) throws Exception { f.getParentFile().mkdirs(); Files.write(f.toPath(), new byte[]{1}); return f; }

    public static void main(String[] a) throws Exception {
        File root = Files.createTempDirectory("leftovers").toRealPath().toFile(), d = new File(root, "DCIM"), other = new File(root, "Other");
        File orig = file(new File(d, "IMG_1.jpg")), copy = file(new File(d, "IMG_1_sp.heic")), name = file(new File(d, ".sp-IMG_2_sp.heic.tmp")), plain = file(new File(d, ".sp-IMG_1.heic.tmp")),
                far = file(new File(other, ".sp-IMG_1_sp.heic.tmp")), png = file(new File(d, ".sp-IMG_1_sp.png.tmp")), tmp = file(new File(d, "IMG_1.tmp"));
        File[] mine = {file(new File(d, ".sp-IMG_1_sp.heic.tmp")), file(new File(d, ".sp-IMG_1_sp.webp.tmp")), file(new File(d, ".sp-IMG_1_sp.mp4.tmp")), file(new File(d, ".sp-IMG_1_sp.pdf.tmp"))};
        for (File f : mine) ok("the name the tools use", f.getPath().equals(CopyPaths.tempPath(CopyPaths.base(orig.getPath()) + "_sp" + f.getName().substring(12, f.getName().length() - 4))));
        for (String bad : new String[]{"", "/", "IMG_1.jpg", "DCIM/IMG_1.jpg", d + "/../Other/IMG_1.jpg", d + "/./IMG_1.jpg", d + "/", other + "/..", d + "/x/../IMG_1.jpg"}) ok("no path: " + bad, Leftovers.ofCopy(bad) == 0);
        ok("its four work files", Leftovers.ofCopy(orig.getPath()) == 4);
        for (File f : mine) ok(f.getName() + " is gone", !f.exists());
        for (File f : new File[]{orig, copy, name, plain, far, png, tmp}) ok(f + " stays", f.isFile());
        ok("nothing left to do", Leftovers.ofCopy(orig.getPath()) == 0);
        java.util.regex.Matcher k = java.util.regex.Pattern.compile("(?:PHOTO|LOSSLESS)\\((\"[^)]*)\\)[,;]").matcher(new String(Files.readAllBytes(new File("app/src/main/java/com/storageplanner/tools/ImageCompressor.java").toPath()), "UTF-8"));
        int kinds = 0;
        while (k.find()) for (String e : k.group(1).replace("\"", "").split(", ")) { kinds++; ok("a kind of picture it knows: " + e, java.util.Arrays.asList("heic", "webp").contains(e)); }
        ok("the kinds were found", kinds == 3);
        // a folder or a link with that name
        File dir = new File(d, ".sp-IMG_1_sp.heic.tmp"); dir.mkdirs(); file(new File(dir, "x"));
        File link = new File(d, ".sp-IMG_1_sp.webp.tmp"); Files.createSymbolicLink(link.toPath(), orig.toPath());
        ok("a folder and a link stay", Leftovers.ofCopy(orig.getPath()) == 0 && dir.isDirectory() && Files.isSymbolicLink(link.toPath()) && orig.isFile());

        // the work folder
        File app = new File(root, "no_backup"), w = Leftovers.workFolder(app);
        ok("no folder", Leftovers.work(app) == 0);
        ok("its place", w.getPath().equals(app + "/cleanup-work"));
        file(new File(w, "video/s1.mp4")); file(new File(w, "image/deep/x.webp")); file(new File(w, "y")); File beside = file(new File(app, "other.bin"));
        Files.createSymbolicLink(new File(w, "out").toPath(), d.toPath()); Files.createSymbolicLink(new File(w, "image/one").toPath(), orig.toPath());
        ok("its files", Leftovers.work(app) == 3 && !new File(w, "video/s1.mp4").exists() && !new File(w, "y").exists());
        ok("nothing else", beside.isFile() && orig.isFile() && copy.isFile() && new File(d, "IMG_1.tmp").isFile());
        File fake = new File(root, "fake"); fake.mkdirs(); Files.createSymbolicLink(new File(fake, "cleanup-work").toPath(), d.toPath());
        ok("a work folder that leads elsewhere", Leftovers.work(fake) == 0 && orig.isFile() && tmp.isFile());
        System.out.println("LeftoversTest: " + n + " checks ok");
    }
}
