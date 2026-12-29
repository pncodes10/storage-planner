package com.storageplanner.tools;

import java.io.File;
import java.io.IOException;

/**
 * Removes what a copy left behind that was cut off (the app was closed while it was made): the hidden work file beside the
 * original, and the app's own work folder. Nothing else can be given to it: the work file's name is worked out here from
 * the original's path, and the work folder is the one named here. Called from the clean-up only, when it is read back,
 * for files whose copy was being made; never while a copy is made. Plain Java, so it can be tested on a desktop.
 */
public final class Leftovers {
    private Leftovers() {}

    /** Every kind of copy a clean-up makes (ImageCompressor.Kind, VideoCompressor, PdfShrinker). */
    static final String[] KINDS = {"heic", "webp", "mp4", "pdf"};
    private static final String WORK = "cleanup-work";

    /** Where the tools keep their own files during a clean-up. noBackup: Context.getNoBackupFilesDir(). */
    public static File workFolder(File noBackup) { return new File(noBackup, WORK); }

    /** Removes the work files of a smaller copy of this file; how many there were. */
    public static int ofCopy(String original) {
        if (!original.startsWith("/") || original.endsWith("/") || (original + "/").contains("/../") || (original + "/").contains("/./")) return 0;
        int n = 0;
        for (String kind : KINDS) {
            File f = new File(CopyPaths.tempPath(CopyPaths.base(original) + CopyPaths.SUFFIX + "." + kind));
            if (f.isFile() && !link(f) && f.delete()) n++;
        }
        return n;
    }

    /** Empties the clean-up's work folder; how many files were in it. */
    public static int work(File noBackup) {
        try {
            File d = workFolder(noBackup);
            if (!d.isDirectory() || !d.getCanonicalPath().equals(noBackup.getCanonicalPath() + "/" + WORK)) return 0;
            return empty(d);
        } catch (IOException e) { return 0; }
    }

    private static int empty(File dir) {
        int n = 0;
        File[] l = dir.listFiles();
        if (l != null) for (File f : l) {
            if (link(f)) continue;                                   // it may lead out of here
            if (f.isDirectory()) { n += empty(f); f.delete(); } else if (f.delete()) n++;
        }
        return n;
    }

    /** Whether this is a link to somewhere else; true also when that can't be told. */
    private static boolean link(File f) {
        try { return !new File(f.getParentFile().getCanonicalFile(), f.getName()).equals(f.getCanonicalFile()); } catch (IOException e) { return true; }
    }
}
