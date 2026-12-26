package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The smaller copies a clean-up made whose original is still on the phone: while the clean-up waits for your answer, after a
 * no, after a stop. Such a copy is not another picture: it takes the original's place once that goes. So it is compared with
 * nothing (no exact copy, no better shot of the same moment, no sent copy), says nothing about how sharp your photos are, and
 * nothing is suggested for it: whatever the plan has for the original and for other files is as if the copy were not there.
 * Once the original is gone it is a file like any other.
 *
 * Told by name and place alone, so it holds after a restart and for copies of earlier versions: IMG_1_sp.webp next to
 * IMG_1.jpg, the same kind of file, and smaller. Pure Java.
 */
public final class SmallCopies {
    private SmallCopies() {}

    /** How the clean-up names them (tools/CopyPaths.SUFFIX). */
    public static final String SUFFIX = "_sp";

    /** The path without its extension. */
    private static String base(String rel) {
        int slash = rel.lastIndexOf('/'), dot = rel.lastIndexOf('.');
        return dot > slash + 1 ? rel.substring(0, dot) : rel;
    }

    /** Copy -> its original, by path. */
    public static Map<String, FileItem> of(Collection<FileItem> files) {
        Map<String, List<FileItem>> named = new HashMap<String, List<FileItem>>();       // the original's path without extension -> what is named like a copy of it
        for (FileItem f : files) {
            String b = base(f.rel);
            if (!b.endsWith(SUFFIX) || b.endsWith("/" + SUFFIX) || b.equals(SUFFIX)) continue;
            String o = b.substring(0, b.length() - SUFFIX.length());
            List<FileItem> l = named.get(o);
            if (l == null) { l = new ArrayList<FileItem>(); named.put(o, l); }
            l.add(f);
        }
        Map<String, FileItem> out = new HashMap<String, FileItem>();
        if (named.isEmpty()) return out;
        for (FileItem f : files) {
            List<FileItem> l = named.get(base(f.rel));
            if (l != null) for (FileItem c : l) if (c.size > 0 && c.size < f.size && Tags.kind(c).equals(Tags.kind(f))) out.put(c.rel, f);
        }
        return out;
    }

    /** These files without such copies: what files are compared with. */
    static List<FileItem> without(List<FileItem> files) {
        Map<String, FileItem> c = of(files);
        if (c.isEmpty()) return files;
        List<FileItem> out = new ArrayList<FileItem>(files.size());
        for (FileItem f : files) if (!c.containsKey(f.rel)) out.add(f);
        return out;
    }
}
