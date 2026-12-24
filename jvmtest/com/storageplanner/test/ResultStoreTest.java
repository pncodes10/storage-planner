package com.storageplanner.test;

import com.storageplanner.core.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Random;

/**
 * Round-trip of the saved results file on an invented phone (RulesEquivalenceTest.scan, plus one file of each kind with
 * every field set): every field of every FileItem / AppItem / Estimates / Scanner.Result survives, the units built from
 * it are identical, files of every older format load, and damaged or foreign files are rejected cleanly. Fields are
 * compared by reflection, and each must differ from its default somewhere, so a field added later without being stored
 * (or tested) fails here.
 */
public final class ResultStoreTest {
    static int checks, fails;

    static void check(String what, boolean ok) {
        checks++;
        if (!ok) { fails++; if (fails <= 20) System.out.println("FAIL " + what); }
    }

    public static void main(String[] args) throws Exception {
        Scanner.Result r = RulesEquivalenceTest.scan(new Random(7));
        for (FileItem f : r.files) if (f.quality != null) faces(f.quality);
        for (FileItem f : r.files) if (f.category != null && PhotoCategory.sortable(f)) {      // as the sorter leaves them: both answers, settled
            f.v2Category = f.category; f.v2Date = f.catDate;
            PhotoCategory.settle(f);
        }
        r.files.add(0, picture());
        r.files.add(1, video());
        r.files.add(2, document());
        Estimates est = new Estimates();
        est.cameraPhoto = 0.3712345678901; est.photoSource = "measured on 12 of your photos"; est.chatSource = null;
        est.screenshotLossless = 0.27; est.screenshotSource = "measured on 5 screenshots ✓ é";
        r.unreadableDirs = 3;

        ResultStore.Saved s = new ResultStore.Saved();
        s.result = r; s.est = est; s.appStats = true; s.sdk = 34;

        byte[] bytes = save(s);
        long t0 = System.nanoTime();
        ResultStore.Saved l = ResultStore.read(new ByteArrayInputStream(bytes));
        double ms = (System.nanoTime() - t0) / 1e6;

        // ---- settings + estimates + result scalars
        check("appStats", l.appStats == s.appStats);
        check("sdk", l.sdk == s.sdk);
        check("the old storage target and plan mode are written as 0", l.targetUsed == 0 && l.mode == 0);
        int estFields = compareFields("Estimates", s.est, l.est);
        int resFields = compareFields("Result", r, l.result);   // scalars; lists compared below

        // ---- every file and app, every field
        check("file count", r.files.size() == l.result.files.size());
        check("app count", r.apps.size() == l.result.apps.size());
        int fileFields = 0, appFields = 0;
        for (int i = 0; i < Math.min(r.files.size(), l.result.files.size()); i++)
            fileFields += compareFields("file " + r.files.get(i).rel, r.files.get(i), l.result.files.get(i));
        for (int i = 0; i < Math.min(r.apps.size(), l.result.apps.size()); i++)
            appFields += compareFields("app " + r.apps.get(i).pkg, r.apps.get(i), l.result.apps.get(i));

        // ---- non-default values are really exercised (otherwise the test proves little)
        int sha = 0, ph = 0, vid = 0, apk = 0, aud = 0, dims = 0, pk = 0;
        for (FileItem f : r.files) {
            if (f.sha256 != null) sha++; if (f.hasPhash) ph++; if (f.vcodec != null) vid++;
            if (f.apkPackage != null) apk++; if (f.vcodec == null && f.bitrate > 0) aud++; if (f.width > 0) dims++; if (f.pkg != null) pk++;
        }
        check("fixture has hashes, phashes, videos, dims", sha > 0 && ph > 0 && vid > 0 && dims > 0);
        for (String name : unset(FileItem.class, new FileItem("a", "b", 0, 0), r.files)) check("the fixture sets FileItem." + name, false);

        // ---- one category: the file keeps both answers, and loading settles them again
        FileItem two = null;
        for (FileItem f : l.result.files) if (f.rel.equals("DCIM/Camera/all.jpg")) two = f;
        check("both answers are kept, Mirage's is the category", PhotoCategory.BILL.equals(two.category) && two.catDate == 1690000000456L
                && PhotoCategory.RECEIPT.equals(two.v2Category) && two.v2Date == 1690000000000L);

        // ---- rebuilt units are identical
        UnitBuilder a = new UnitBuilder(r, s.est, s.sdk), b = new UnitBuilder(l.result, l.est, l.sdk);
        check("unit count", a.units.size() == b.units.size());
        for (int i = 0; i < Math.min(a.units.size(), b.units.size()); i++) {
            Unit x = a.units.get(i), y = b.units.get(i);
            boolean same = x.id.equals(y.id) && x.options.size() == y.options.size();
            for (int k = 0; same && k < x.options.size(); k++) {
                Option o = x.options.get(k), p = y.options.get(k);
                same = o.technique.equals(p.technique) && o.saved == p.saved && o.risk == p.risk && o.exact == p.exact && o.why.equals(p.why);
            }
            check("unit " + x.id, same);
        }
        check("detections", a.det.duplicateOf.equals(b.det.duplicateOf) && a.det.burstExtraOf.equals(b.det.burstExtraOf)
                && a.det.sentCopyOf.equals(b.det.sentCopyOf) && a.det.blurry.equals(b.det.blurry));

        // ---- photo quality of near-identical shots is saved (format 2) and restored exactly
        int withQ = 0, withFaces = 0;
        for (FileItem f : r.files) if (f.quality != null) { withQ++; if (f.quality.faces > 0) withFaces++; }
        check("fixture has measured near-identical shots", withQ > 0);
        System.out.printf("  photo quality saved for %d near-identical shots (%d with faces)%n", withQ, withFaces);

        // ---- a file saved by 4.6.1 (format 18, with a storage target and a plan mode) loads; both are ignored by the app
        s.targetUsed = 70000000000L; s.mode = 1;
        ByteArrayOutputStream b18 = new ByteArrayOutputStream();
        ResultStore.write(b18, s, 18);
        ResultStore.Saved was = ResultStore.read(new ByteArrayInputStream(b18.toByteArray()));
        s.targetUsed = 0; s.mode = 0;
        check("4.6.1's file loads with its target and mode", was.targetUsed == 70000000000L && was.mode == 1 && was.result.files.size() == r.files.size()
                && new UnitBuilder(was.result, was.est, was.sdk).units.size() == a.units.size());

        // ---- a file saved by app 1.2-1.4 (format 1) still loads; it simply has no photo quality
        ByteArrayOutputStream b1 = new ByteArrayOutputStream();
        ResultStore.write(b1, s, 1);
        ResultStore.Saved old = ResultStore.read(new ByteArrayInputStream(b1.toByteArray()));
        boolean oldOk = old.result.files.size() == r.files.size();
        for (int i = 0; oldOk && i < r.files.size(); i++) {
            FileItem x = r.files.get(i), y = old.result.files.get(i);
            oldOk = y.quality == null && x.rel.equals(y.rel) && x.size == y.size && x.phash == y.phash && x.sharp == y.sharp;
        }
        check("format 1 file loads (no quality)", oldOk);
        check("format 1 still gives a plan (from what it knew)", !new UnitBuilder(old.result, old.est, old.sdk).units.isEmpty());

        // ---- picture measurements (format 4): every field of every sorted picture survives
        int withSig = 0;
        for (FileItem f : r.files) if (f.signals != null) withSig++;
        check("fixture has pictures with measurements", withSig > 0);
        FileItem own = new FileItem("DCIM/Camera/sig.jpg", "/sdcard/DCIM/Camera/sig.jpg", 1234, 5678);
        own.area = "camera"; own.type = "jpeg";
        ImageSignals.S sg = new ImageSignals.S();
        sg.meanLuma = 101.25; sg.darkFrac = 0.125; sg.contrast = 33.5; sg.colorful = 17.75; sg.paper = 0.0625; sg.flat = 0.5; sg.sharp = 0.375;
        sg.textBlobs = 77; sg.textArea = 0.015625; sg.textLines = 6; sg.textHeight = 0.03125; sg.bigText = 0.25;
        sg.whiteLevel = 161; sg.pagePaper = 0.875; sg.smooth = 0.9375; sg.ink = 0.0234375; sg.inkBands = 7; sg.glare = 0.1875; sg.peakSharp = 0.4375;
        own.signals = sg; own.sortVersion = 1; own.eyeFaces = 3; own.eyesOpen = 2;
        FileItem none = new FileItem("DCIM/Camera/none.jpg", "/sdcard/DCIM/Camera/none.jpg", 10, 20);
        none.area = "camera"; none.type = "jpeg";
        r.files.add(own); r.files.add(none);
        ResultStore.Saved l4 = ResultStore.read(new ByteArrayInputStream(save(s)));
        FileItem own4 = l4.result.files.get(l4.result.files.size() - 2), none4 = l4.result.files.get(l4.result.files.size() - 1);
        check("v5 signals kept (every field, page measurements included)", own4.signals != null && compareFields("signals", sg, own4.signals) == 19);
        check("v5 sorting version kept", own4.sortVersion == 1 && none4.sortVersion == 0);
        check("v5 unmeasured stays null", none4.signals == null);
        check("v6 eyes kept", own4.eyeFaces == 3 && own4.eyesOpen == 2);
        check("v6 eyes not looked at stay -1", none4.eyeFaces == -1 && none4.eyesOpen == -1);
        ByteArrayOutputStream b5 = new ByteArrayOutputStream();
        ResultStore.write(b5, s, 5);
        ResultStore.Saved l5 = ResultStore.read(new ByteArrayInputStream(b5.toByteArray()));
        FileItem own5 = l5.result.files.get(l5.result.files.size() - 2);
        check("v7 glare kept", own4.signals.glare == 0.1875);
        ByteArrayOutputStream b6 = new ByteArrayOutputStream();
        PhotoQuality.Q keptQ = r.files.get(0).quality;
        r.files.get(0).quality = new PhotoQuality.Q();
        ResultStore.write(b6, s, 6);
        ResultStore.Saved l6 = ResultStore.read(new ByteArrayInputStream(b6.toByteArray()));
        FileItem own6 = l6.result.files.get(l6.result.files.size() - 2);
        ByteArrayOutputStream b7 = new ByteArrayOutputStream();
        ResultStore.write(b7, s, 7);
        FileItem own7 = ResultStore.read(new ByteArrayInputStream(b7.toByteArray())).result.files.get(r.files.size() - 2);
        check("format 7 file loads: sharpest parts not measured, glare kept", own7.signals.peakSharp == -1 && own7.signals.glare == 0.1875);
        check("format 6 file loads: glare not measured, eyes kept", own6.signals.glare == -1 && own6.eyeFaces == 3 && own6.signals.inkBands == 7);
        check("format 6 file loads: similar-shot quality dropped (measured before grain was ignored)", l6.result.files.get(0).quality == null);
        check("format 7 keeps similar-shot quality", ResultStore.read(new ByteArrayInputStream(save(s))).result.files.get(0).quality != null);
        r.files.get(0).quality = keptQ;
        check("format 5 file loads, eyes unknown", own5.eyeFaces == -1 && own5.eyesOpen == -1 && own5.sortVersion == 1);
        // a file saved by the previous app version (format 4): signals load without the page measurements, and the
        // picture counts as sorted by an older version, so the next scan measures and sorts it again
        ByteArrayOutputStream b4 = new ByteArrayOutputStream();
        ResultStore.write(b4, s, 4);
        ResultStore.Saved l4old = ResultStore.read(new ByteArrayInputStream(b4.toByteArray()));
        FileItem own4o = l4old.result.files.get(l4old.result.files.size() - 2);
        check("format 4 file loads: old signals kept, page measurements 'not measured', sort version 0",
                own4o.signals != null && own4o.signals.meanLuma == sg.meanLuma && own4o.signals.textBlobs == 77 && own4o.signals.whiteLevel == -1
                && own4o.signals.pagePaper == -1 && own4o.signals.smooth == -1 && own4o.signals.ink == -1 && own4o.signals.inkBands == -1
                && own4o.sortVersion == 0 && !own4o.signals.page() && own4o.category == null == (own.category == null));
        check("format 4 file loads for every file", l4old.result.files.size() == r.files.size());
        check("a damaged ink band count is refused", refusedInkBands(s));
        ByteArrayOutputStream b3 = new ByteArrayOutputStream();
        ResultStore.write(b3, s, 3);
        ResultStore.Saved l3 = ResultStore.read(new ByteArrayInputStream(b3.toByteArray()));
        boolean v3ok = l3.result.files.size() == r.files.size();
        for (int i = 0; v3ok && i < r.files.size(); i++) {
            FileItem x = r.files.get(i), y = l3.result.files.get(i);
            v3ok = y.signals == null && x.rel.equals(y.rel) && Objects.equals(x.v2Category != null ? x.v2Category : x.category, y.category) && x.faces == y.faces && x.sharp == y.sharp;
        }
        check("format 3 file loads (signals null, the rest intact)", v3ok);
        r.files.remove(r.files.size() - 1); r.files.remove(r.files.size() - 1);

        // ---- determinism: saving the loaded copy gives the same bytes
        check("re-save identical bytes", Arrays.equals(bytes, save(l)));

        System.out.printf("round trip: %d files x %d fields, %d apps x %d fields, %d estimate fields, %d result fields; %d bytes (%.1f per file), load %.0f ms%n",
                r.files.size(), r.files.isEmpty() ? 0 : fileFields / r.files.size(), r.apps.size(), r.apps.isEmpty() ? 0 : appFields / r.apps.size(),
                estFields, resFields, bytes.length, bytes.length / (double) Math.max(1, r.files.size()), ms);
        System.out.printf("  exercised: %d sha256, %d phash, %d video, %d audio, %d apk, %d with dims, %d with owner pkg%n", sha, ph, vid, aud, apk, dims, pk);

        // ---- damaged / foreign input is rejected cleanly
        int truncs = 0;
        Random rnd = new Random(42);
        List<Integer> cuts = new ArrayList<Integer>();
        for (int n = 0; n < 64 && n < bytes.length; n++) cuts.add(n);
        for (int n = 0; n < 300; n++) cuts.add(rnd.nextInt(bytes.length));
        for (int n = 1; n <= 16; n++) cuts.add(bytes.length - n);
        for (int cut : cuts) { rejected("truncated at " + cut, Arrays.copyOf(bytes, cut)); truncs++; }
        int flips = 0;
        for (int n = 0; n < 300; n++) {
            byte[] c = bytes.clone();
            int pos = n < 8 ? n : rnd.nextInt(c.length);
            c[pos] ^= (byte) (1 << rnd.nextInt(8));
            rejected("bit flip at " + pos, c); flips++;
        }
        byte[] v = bytes.clone(); v[7]++;
        rejected("wrong version", v);
        byte[] v0 = bytes.clone(); v0[4] = 0; v0[5] = 0; v0[6] = 0; v0[7] = 0;
        rejected("version 0", v0);
        byte[] g = new byte[4096]; rnd.nextBytes(g);
        rejected("random garbage", g);
        rejected("empty", new byte[0]);
        byte[] extra = Arrays.copyOf(bytes, bytes.length + 8);   // trailing bytes are ignored, still valid
        check("trailing bytes tolerated", ResultStore.tryRead(new ByteArrayInputStream(extra)) != null);
        System.out.printf("  rejected cleanly: %d truncations, %d bit flips, wrong version, version 0, garbage, empty%n", truncs, flips);

        System.out.println((checks - fails) + "/" + checks + " result store checks pass");
        if (fails > 0) System.exit(1);
    }

    // ------------------------------------------------------------------ the invented files with every field set
    static FileItem picture() {
        FileItem f = new FileItem("DCIM/Camera/all.jpg", "/sdcard/DCIM/Camera/all.jpg", 4000000, 1700000000000L);
        f.area = "camera"; f.type = "jpeg"; f.pkg = "com.a.one"; f.sha256 = "sha-all"; f.hasPhash = true; f.phash = 0x123456789ABCDEFL; f.sharp = 41.5;
        f.width = 4000; f.height = 3000;
        f.v2Category = PhotoCategory.RECEIPT; f.code = "UPI"; f.v2Date = 1690000000000L; f.text = "some words ✓ é"; f.textPending = true;
        f.faces = 3; f.eyeFaces = 2; f.eyesOpen = 1; f.faceEdge = 1; f.facesUnsure = 2; f.sortVersion = 4;
        f.favourite = Boolean.TRUE; f.taken = 1690000000123L; f.motionBytes = 1234;
        f.scene = new float[]{0.125f, 0.25f, 0.375f, 0.5f, 0.0625f}; f.aesthetic = 5.25f; f.sceneVersion = 3;
        f.faceSize = 0.25f; f.smiling = 2; f.looking = 1;
        f.mirageVersion = 2; f.mirageStyle = "photograph"; f.miragePeople = 2; f.mirageObjects = "person, dog"; f.mirageScores = new float[]{0.75f, 0.5f};
        f.mirageScene = "setting=outdoor"; f.mirageReference = true; f.mirageProof = 1; f.mirageSees = true; f.v3Category = PhotoCategory.BILL; f.v3Date = 1690000000456L;
        PhotoCategory.settle(f);                               // the one category: Mirage's, once it has looked
        f.pending = true;
        PhotoQuality.Q q = new PhotoQuality.Q();
        q.faces = 2; q.openFaces = 1; q.eyes = 0.5; q.faceSharp = 12.5; q.faceLuma = 99.5; q.sharp = 41.5; q.meanLuma = 120.25; q.clipHi = 0.125; q.clipLo = 0.0625; q.cutOff = 1;
        faces(q);
        f.quality = q;
        ImageSignals.S g = new ImageSignals.S();
        g.meanLuma = 100; g.inkBands = 3; g.glare = 0.25;
        f.signals = g;
        return f;
    }

    /** The numbers of every face as measured today (7 each), and the counts taken from them. */
    static void faces(PhotoQuality.Q q) {
        q.face = new float[q.faces * 7];
        for (int i = 0; i < q.face.length; i++) q.face[i] = 0.0625f * (1 + i % 14);
        try {
            java.lang.reflect.Method m = PhotoQuality.class.getDeclaredMethod("countPeople", PhotoQuality.Q.class);
            m.setAccessible(true);
            m.invoke(null, q);
        } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
    }

    static FileItem video() {
        FileItem f = new FileItem("DCIM/Camera/all.mp4", "/sdcard/DCIM/Camera/all.mp4", 90000000, 1700000000000L);
        f.area = "camera"; f.type = "mp4"; f.vcodec = "video/avc"; f.bitrate = 17000000; f.durationMs = 42000; f.fps = 29.5f; f.width = 1920; f.height = 1080;
        f.videoVersion = 2; f.vFrames = 5; f.vDark = 2; f.vMotion = 3.5; f.vSharpMax = 20.5; f.vPeople = 2; f.vWords = 7; f.vHash = 0xABCDEFL; f.vHashed = true;
        f.vIndexed = true; f.vKeyframes = 40; f.vLowDetail = 0.25; f.vStill = 0.5; f.vAudio = 1; f.vQuiet = 0.75;
        return f;
    }

    static FileItem document() {
        FileItem f = new FileItem("Download/all.pdf", "/sdcard/Download/all.pdf", 12000000, 1700000000000L);
        f.area = "download"; f.type = "pdf"; f.pdfVersion = 3; f.pdfPages = 12; f.pdfScan = 1; f.apkPackage = "com.b.two"; f.apkVersion = 11;
        return f;
    }

    /** Fields of c that have their default value (as in fresh) in every item of l. */
    static List<String> unset(Class<?> c, Object fresh, List<?> l) throws IllegalAccessException {
        List<String> out = new ArrayList<String>();
        for (Field f : c.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            f.setAccessible(true);
            boolean set = false;
            for (Object o : l) if (!Objects.equals(f.get(o), f.get(fresh))) { set = true; break; }
            if (!set) out.add(f.getName());
        }
        return out;
    }

    static byte[] save(ResultStore.Saved s) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ResultStore.write(bo, s);
        return bo.toByteArray();
    }

    /** A saved file whose ink band count is out of range (more than 8) must be refused. */
    static boolean refusedInkBands(ResultStore.Saved s) throws IOException {
        FileItem x = s.result.files.get(s.result.files.size() - 2);
        int was = x.signals.inkBands;
        x.signals.inkBands = 99;
        byte[] bad = save(s);
        x.signals.inkBands = was;
        try { ResultStore.read(new ByteArrayInputStream(bad)); return false; } catch (IOException e) { return true; }
    }

    /** read must throw IOException (never anything else), tryRead must return null. */
    static void rejected(String what, byte[] data) {
        boolean ok;
        try { ResultStore.read(new ByteArrayInputStream(data)); ok = false; }
        catch (IOException e) { ok = true; }
        catch (Throwable t) { ok = false; System.out.println("  unexpected " + t + " for " + what); }
        check(what + " -> IOException", ok);
        check(what + " -> tryRead null", ResultStore.tryRead(new ByteArrayInputStream(data)) == null);
    }

    /** Compares every non-static, non-collection field; returns how many were compared. */
    static int compareFields(String what, Object x, Object y) throws IllegalAccessException {
        int n = 0;
        for (Field f : x.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || java.util.Collection.class.isAssignableFrom(f.getType())) continue;
            f.setAccessible(true);
            Object u = f.get(x), w = f.get(y);
            if (u instanceof com.storageplanner.core.PhotoQuality.Q || w instanceof com.storageplanner.core.PhotoQuality.Q) {
                check(what + "." + f.getName() + " presence", (u == null) == (w == null));
                if (u != null && w != null) n += compareFields(what + "." + f.getName(), u, w);
                else n++;
                continue;
            }
            if (u instanceof ImageSignals.S || w instanceof ImageSignals.S) {
                check(what + "." + f.getName() + " presence", (u == null) == (w == null));
                if (u != null && w != null) n += compareFields(what + "." + f.getName(), u, w);
                else n++;
                continue;
            }
            if (u instanceof float[] && w instanceof float[]) { check(what + "." + f.getName(), Arrays.equals((float[]) u, (float[]) w)); n++; continue; }
            check(what + "." + f.getName() + " " + u + " vs " + w, Objects.equals(u, w));
            n++;
        }
        return n;
    }
}
