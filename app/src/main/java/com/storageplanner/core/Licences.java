package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The one list behind Settings > About > Open-source licences: the app's own licence and every third-party component that is
 * packed in the APK, downloaded by the app, or whose data the shipped files were built from. Each entry names the licence
 * files (asset paths) shown in full. LicencesTest checks every listed file exists, and tools/audit_apk.py checks the APK
 * carries exactly these files. Build-only tools that do not ship are not listed.
 *
 * Apache-2.0 NOTICE files: ZXing has one (shipped as assets/licences/NOTICE-zxing.txt, a copy of the NOTICE in the source
 * folder). The Cactus engine release has no NOTICE file upstream; tesseract.js, tesseract.js-core and Keras Applications
 * ship none either.
 */
public final class Licences {
    private Licences() {}

    /** Asset folder paths are relative to the APK's assets/. */
    public static final String APP_LICENCE_FILE = "licences/LICENSE-app.txt";

    public static final class Entry {
        public final String id, name, use, licence, copyright, url;
        /** Pairs of (label, asset path): the full licence text(s) for this component. */
        public final String[][] files;
        Entry(String id, String name, String use, String licence, String copyright, String url, String[][] files) {
            this.id = id; this.name = name; this.use = use; this.licence = licence; this.copyright = copyright; this.url = url; this.files = files;
        }
    }

    private static String[][] f(String... labelPath) {
        String[][] r = new String[labelPath.length / 2][];
        for (int i = 0; i < r.length; i++) r[i] = new String[] {labelPath[2 * i], labelPath[2 * i + 1]};
        return r;
    }

    /** The app itself first, then the parts it uses. */
    public static final Entry APP = new Entry("app", "Storage Planner", "This app's own code", "MIT",
            "Copyright (c) 2026 pncodes10", "https://github.com/pncodes10/storage-planner",
            f("Licence", APP_LICENCE_FILE));

    private static final List<Entry> THIRD_PARTY;
    static {
        List<Entry> l = new ArrayList<Entry>();
        l.add(new Entry("cactus", "Cactus engine", "Runs the Mirage model on the phone (linked into the app's native library libmirage.so)",
                "Apache License 2.0", "Cactus Compute, Inc.", "https://github.com/cactus-compute/cactus",
                f("Licence", "mirage/LICENSE-cactus.txt")));
        l.add(new Entry("mirage", "Mirage model", "Names what is in a picture and reads its text (22 MB, downloaded by the app the first time it is used; not packed in the APK)",
                "Apache License 2.0", "Cactus Compute, Inc.", "https://huggingface.co/Cactus-Compute/mirage",
                f("Licence", "mirage/LICENSE-cactus.txt")));
        l.add(new Entry("tesseract", "Tesseract OCR engine and English data (tessdata_fast)", "Reads text in pictures and documents, offline",
                "Apache License 2.0", "Tesseract OCR authors (Google and contributors)", "https://github.com/tesseract-ocr/tesseract",
                f("Licence", "ocr/LICENSE-tesseract.js.md")));
        l.add(new Entry("tesseract-js", "tesseract.js", "JavaScript wrapper that runs Tesseract inside the app's text reader",
                "Apache License 2.0", "tesseract.js authors", "https://github.com/naptha/tesseract.js",
                f("Licence", "ocr/LICENSE-tesseract.js.md")));
        l.add(new Entry("tesseract-js-core", "tesseract.js-core", "Tesseract compiled to WebAssembly",
                "Apache License 2.0", "tesseract.js-core authors", "https://github.com/naptha/tesseract.js-core",
                f("Licence", "ocr/LICENSE-tesseract.js-core")));
        l.add(new Entry("yunet", "YuNet face detector", "Finds faces, eyes, nose and mouth in pictures (weights converted for the app from OpenCV Zoo)",
                "MIT", "Copyright (c) 2020 Shiqi Yu", "https://github.com/opencv/opencv_zoo/tree/main/models/face_detection_yunet",
                f("Licence", "faces/LICENSE-yunet.txt")));
        l.add(new Entry("keras-mobilenet", "MobileNetV3-Small weights (Keras Applications)", "Tells food, nature, pets and vehicles apart in the scene check",
                "Apache License 2.0", "The Keras authors and Google", "https://keras.io/api/applications/",
                f("Licence", "scene/LICENSE-keras-applications.txt")));
        l.add(new Entry("zxing", "ZXing (\"Zebra Crossing\")", "Reads QR codes and barcodes (decoder code, unmodified)",
                "Apache License 2.0", "ZXing authors", "https://github.com/zxing/zxing",
                f("Licence", "licences/LICENSE-zxing.txt", "Notice", "licences/NOTICE-zxing.txt")));
        l.add(new Entry("wordnet", "WordNet 3.0", "The word-to-group table that lets Mirage's names (SUV, car, vehicle) be searched and grouped together was built from it",
                "WordNet 3.0 licence (Princeton University)", "WordNet 3.0 Copyright 2006 by Princeton University", "https://wordnet.princeton.edu/",
                f("Licence", "licences/LICENSE-wordnet.txt")));
        THIRD_PARTY = Collections.unmodifiableList(l);
    }

    /** The third-party components, in the order shown. */
    public static List<Entry> thirdParty() { return THIRD_PARTY; }

    /** The entry with this id (the app's own included), or null. */
    public static Entry find(String id) {
        if (APP.id.equals(id)) return APP;
        for (Entry e : THIRD_PARTY) if (e.id.equals(id)) return e;
        return null;
    }

    /** Every licence file the page can show (asset paths, no repeats). */
    public static List<String> allFiles() {
        List<String> r = new ArrayList<String>();
        List<Entry> all = new ArrayList<Entry>();
        all.add(APP);
        all.addAll(THIRD_PARTY);
        for (Entry e : all) for (String[] p : e.files) if (!r.contains(p[1])) r.add(p[1]);
        return r;
    }
}
