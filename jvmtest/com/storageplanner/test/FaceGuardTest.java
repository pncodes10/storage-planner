package com.storageplanner.test;

import com.storageplanner.core.*;
import com.storageplanner.core.Scanner;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.*;

/**
 * Faces the scan is not sure of (3.7): an unsure face on the small copy counts only if the bigger copy finds it too,
 * and not when Mirage looked and named nobody; faces cut off by the edge (the face_cut_off tag, and a worse shot among
 * near-identical ones); both are saved with the results.
 * usage: FaceGuardTest
 */
public final class FaceGuardTest {
    static int checks, fails;

    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    /** One face in Faces' layout: x, y between the eyes, eye distance, score (eyes on either side). */
    static float[] face(float x, float y, float d, float score) {
        float[] f = new float[Faces.F];
        Arrays.fill(f, Float.NaN);
        f[0] = x; f[1] = y; f[2] = d; f[3] = score; f[4] = x - d / 2; f[5] = y; f[6] = x + d / 2; f[7] = y;
        return f;
    }

    static float[] cat(float[]... fs) {
        float[] o = new float[fs.length * Faces.F];
        for (int i = 0; i < fs.length; i++) System.arraycopy(fs[i], 0, o, i * Faces.F, Faces.F);
        return o;
    }

    public static void main(String[] a) throws Exception {
        // ---- cut off by the edge (512 x 384 picture)
        check("a face in the middle is not cut off", !Faces.cutOff(face(256, 160, 40, 0.9f), 0, 512, 384));
        check("a face half out on the left is", Faces.cutOff(face(20, 160, 40, 0.9f), 0, 512, 384));
        check("a face with its chin below the frame is", Faces.cutOff(face(256, 360, 40, 0.9f), 0, 512, 384));
        check("a face just touching the top is not", !Faces.cutOff(face(256, 60, 40, 0.9f), 0, 512, 384));
        float[] three = cat(face(256, 160, 40, 0.95f), face(10, 160, 40, 0.75f), face(400, 100, 3, 0.9f));
        check("counted, unsure, cut off: a 3 px face does not count", Faces.count(three) == 2 && Faces.unsure(three) == 1 && Faces.cutOffCount(three, 512, 384) == 1);

        // ---- the price tag: an unsure face on the small copy that the bigger copy (2x) does not find
        float[] tag = cat(face(140, 23, 60, 0.72f));
        float[] none = cat(face(280, 46, 120, 0.58f));
        check("an unsure face the bigger copy does not find is not counted", Faces.count(Faces.confirm(tag, none, 0.5, 0.5)) == 0);
        check("nor when the bigger copy finds nothing at all", Faces.count(Faces.confirm(tag, new float[0], 0.5, 0.5)) == 0);
        float[] there = cat(face(284, 50, 118, 0.83f));
        float[] kept = Faces.confirm(tag, there, 0.5, 0.5);
        check("one it finds too counts, with the better score", Faces.count(kept) == 1 && Math.abs(kept[3] - 0.83f) < 1e-6 && Faces.unsure(kept) == 0);
        float[] far = cat(face(900, 600, 118, 0.95f));
        check("a face elsewhere in the bigger copy does not confirm it", Faces.count(Faces.confirm(tag, far, 0.5, 0.5)) == 0);
        float[] sure = cat(face(256, 160, 40, 0.92f));
        check("a sure face is kept whatever the bigger copy says", Faces.count(Faces.confirm(sure, new float[0], 0.5, 0.5)) == 1);

        // ---- Mirage named nobody
        FileItem p = pic("x", 1, 1, PhotoCategory.PEOPLE);
        Faces.dropUnsure(p, 0);
        check("only unsure faces and Mirage saw nobody: no faces, a photo", p.faces == 0 && p.facesUnsure == 0 && p.faceEdge == 0 && p.eyeFaces == -1
                && PhotoCategory.PHOTO.equals(p.category));
        FileItem q = pic("x", 1, 1, PhotoCategory.PEOPLE);
        Faces.dropUnsure(q, 1);
        check("Mirage saw a person: the face stays", q.faces == 1 && PhotoCategory.PEOPLE.equals(q.category));
        FileItem r2 = pic("y", 2, 1, PhotoCategory.PEOPLE);
        Faces.dropUnsure(r2, 0);
        check("a sure face as well: both stay", r2.faces == 2 && PhotoCategory.PEOPLE.equals(r2.category));

        // ---- the tag, and the trained model sees it
        Scanner.Result res = new Scanner.Result();
        res.now = 1795000000000L;
        FileItem cut = pic("a", 1, 0, PhotoCategory.PEOPLE); cut.faceEdge = 1;
        FileItem whole = pic("b", 1, 0, PhotoCategory.PEOPLE); whole.faceEdge = 0;
        FileItem old = pic("c", 1, 0, PhotoCategory.PEOPLE); old.faceEdge = -1;
        FileItem nobody = pic("d", 0, 0, PhotoCategory.PHOTO); nobody.faceEdge = 0;
        res.files.addAll(Arrays.asList(cut, whole, old, nobody));
        UnitBuilder ub = new UnitBuilder(res, new Estimates(), 34, RuleSet.defaults());
        Tags.Context ctx = Tags.context(res, ub.det);
        check("face_cut_off: yes, no, not known, no faces", Boolean.TRUE.equals(Tags.of(cut, ctx, res.now).flagTag(Tags.FACE_CUT_OFF))
                && Boolean.FALSE.equals(Tags.of(whole, ctx, res.now).flagTag(Tags.FACE_CUT_OFF))
                && Tags.of(old, ctx, res.now).flagTag(Tags.FACE_CUT_OFF) == null
                && Boolean.FALSE.equals(Tags.of(nobody, ctx, res.now).flagTag(Tags.FACE_CUT_OFF)));
        check("the trained model's features have it", Arrays.asList(Learner.features(Tags.of(cut, ctx, res.now))).contains("face_cut_off=yes"));

        // ---- near-identical shots: someone cut off loses
        PhotoQuality.Q in = shot(0), out = shot(1);
        int best = PhotoQuality.best(Arrays.asList(out, in));
        check("the shot with nobody cut off is kept", best == 1 && PhotoQuality.reasons(in, out).contains("Nobody cut off by the edge"));
        check("not known (measured before 3.7): no penalty", PhotoQuality.scores(Arrays.asList(shot(-1), shot(0)))[0] == PhotoQuality.scores(Arrays.asList(shot(-1), shot(0)))[1]);

        // ---- saved with the results; older files load as "not known"
        whole.quality = shot(1);
        ResultStore.Saved sv = new ResultStore.Saved();
        sv.result = res; sv.est = new Estimates();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ResultStore.write(bo, sv);
        Scanner.Result back = ResultStore.read(new ByteArrayInputStream(bo.toByteArray())).result;
        FileItem c2 = byRel(back, cut.rel), w2 = byRel(back, whole.rel);
        check("saved and read back", c2.faceEdge == 1 && c2.facesUnsure == 0 && w2.faceEdge == 0 && w2.quality != null && w2.quality.cutOff == 1);
        bo = new ByteArrayOutputStream();
        ResultStore.write(bo, sv, 16);
        back = ResultStore.read(new ByteArrayInputStream(bo.toByteArray())).result;
        check("a file from 3.6 loads with them not known", byRel(back, cut.rel).faceEdge == -1 && byRel(back, whole.rel).quality.cutOff == -1);

        System.out.println("FaceGuardTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }

    static FileItem pic(String name, int faces, int unsure, String category) {
        FileItem f = new FileItem("DCIM/Camera/" + name + ".jpg", "/sd/DCIM/Camera/" + name + ".jpg", 3000000, 1795000000000L - 5 * 86400000L);
        f.area = "camera"; f.type = "jpeg"; f.width = 4000; f.height = 3000; f.category = category; f.sortVersion = 7;
        f.faces = faces; f.facesUnsure = unsure; f.faceEdge = 0; f.eyeFaces = faces; f.eyesOpen = faces;
        return f;
    }

    static PhotoQuality.Q shot(int cutOff) {
        PhotoQuality.Q q = new PhotoQuality.Q();
        q.faces = 1; q.openFaces = 1; q.eyes = 0.9; q.faceSharp = 100; q.faceLuma = 140; q.sharp = 50; q.meanLuma = 120;
        q.face = new float[] {0.5f, 0.4f, 0.1f, 0.9f, 0.95f, Float.NaN, Float.NaN};
        q.cutOff = cutOff;
        return q;
    }

    static FileItem byRel(Scanner.Result r, String rel) { for (FileItem f : r.files) if (f.rel.equals(rel)) return f; return null; }
}
