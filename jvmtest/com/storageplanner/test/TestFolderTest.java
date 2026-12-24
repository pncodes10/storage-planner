package com.storageplanner.test;

import com.storageplanner.core.FileItem;
import com.storageplanner.core.Scanner;
import com.storageplanner.core.TestFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Test mode's folder: what counts as inside it (nothing else may be cleaned up in test mode), and that the normal analysis skips it. */
public final class TestFolderTest {
    static int checks, fails;

    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    static File text(File f, String s) throws Exception { f.getParentFile().mkdirs(); Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8)); return f; }

    public static void main(String[] args) throws Exception {
        File dev = Files.createTempDirectory("testfolder").toFile(), sd = new File(dev, "sdcard"), root = new File(sd, TestFolder.NAME);
        text(new File(dev, "meta/usagestats.json"), "{}");
        File in = text(new File(root, "DCIM/Camera/a.jpg"), "a"), real = text(new File(sd, "DCIM/Camera/real.jpg"), "real");
        File near = text(new File(sd, TestFolder.NAME + "2/b.jpg"), "b");
        Files.createSymbolicLink(new File(root, "out").toPath(), new File(sd, "DCIM").toPath());

        check("a file in it is inside", TestFolder.inside(root, in.getPath()));
        check("a file that does not exist yet is inside", TestFolder.inside(root, new File(root, "x/y.jpg").getPath()));
        check("a real file is not", !TestFolder.inside(root, real.getPath()));
        check("a folder whose name only starts the same is not", !TestFolder.inside(root, near.getPath()));
        check("the folder itself is not", !TestFolder.inside(root, root.getPath()) && !TestFolder.inside(root, root.getPath() + "/"));
        check(".. out of it is not", !TestFolder.inside(root, root.getPath() + "/../DCIM/Camera/real.jpg"));
        check(".. that stays in it is", TestFolder.inside(root, root.getPath() + "/Download/../DCIM/Camera/a.jpg"));
        check("a link out of it is not", !TestFolder.inside(root, root.getPath() + "/out/Camera/real.jpg"));
        check("nothing is not", !TestFolder.inside(root, null) && !TestFolder.inside(root, "") && !TestFolder.inside(null, in.getPath()));

        check("covers the folder and what is in it, nothing else", TestFolder.covers(TestFolder.NAME) && TestFolder.covers(TestFolder.NAME + "/a") && !TestFolder.covers(TestFolder.NAME + "2/a")
                && !TestFolder.covers("DCIM/" + TestFolder.NAME) && !TestFolder.covers(""));

        Scanner.Result r = Scanner.scan(new JvmPlatform(dev.getPath()), new Scanner.Progress() {
            public void update(String stage, int done, int total) {}
            public boolean cancelled() { return false; }
        });
        boolean seen = false, tests = false;
        for (FileItem f : r.files) { seen |= f.rel.equals("DCIM/Camera/real.jpg"); tests |= TestFolder.covers(f.rel); }
        check("the normal analysis sees the real files and skips the test folder", seen && !tests);

        System.out.println((checks - fails) + "/" + checks + " test folder checks pass");
        if (fails > 0) System.exit(1);
    }
}
