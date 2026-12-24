package com.storageplanner.core;

import java.util.List;

/**
 * Face lists as the Platform hands them over: F floats per face
 * {x between the eyes, y, eye distance, score 0..1, x1, y1, x2, y2, nose x, y, mouth corner x, y, other mouth corner x, y}
 * where (x1, y1) is the eye on the image's left and the first mouth corner is the one on the same side as that eye.
 * Nose and mouth are NaN when the detector does not give them (Android's own detector).
 */
public final class Faces {
    private Faces() {}

    public static final int F = 14;
    /** The detector works on a copy whose long edge is at most this (YuNet's training size). */
    public static final int DETECT_EDGE = 640;

    /** Candidates scoring at least this (but below PhotoQuality.MIN_FACE_CONFIDENCE) get a second, closer look. */
    public static final float LOOK_AGAIN = 0.45f;
    /** Long edge of the crop used for the second look; the crop is taken at full resolution when it fits. */
    static final int CROP_EDGE = 320;
    /** The crop is this many face-box sizes wide. */
    static double CROP_BOXES = 2;
    /** Set to false to see the first pass only (the Lab and tests compare both). */
    public static boolean secondLook = true;

    /** YuNet faces in an ARGB picture, in that picture's pixels (all with score >= 0.3; callers apply their own bar). */
    public static float[] detect(FaceNet net, int[] argb, int w, int h) { return detect(net, argb, w, h, DETECT_EDGE); }

    /**
     * Same, on a copy whose long edge is at most edge. A face that is small in that copy can score just under the bar
     * (a 24 px face in a dark photo: 0.69). So each such candidate is looked at again on a crop around it, taken from
     * the full picture, where it is bigger; the closer look's score replaces the first one.
     */
    public static float[] detect(FaceNet net, int[] argb, int w, int h, int edge) {
        double s = Math.min(1.0, edge / (double) Math.max(w, h));
        int sw = Math.max(1, (int) Math.round(w * s)), sh = Math.max(1, (int) Math.round(h * s));
        int[] px = s >= 1.0 ? argb : Sorter.shrink(argb, w, h, sw, sh);
        List<float[]> d = net.detect(px, sw, sh, 0.3f, 0.3f);
        double fx = w / (double) sw, fy = h / (double) sh;
        List<float[]> out = new java.util.ArrayList<float[]>();
        for (float[] f : d) out.add(map(f, fx, fy, 0, 0));
        if (secondLook && s < 1.0)
            for (int i = 0; i < out.size(); i++) {
                float[] f = out.get(i);
                if (f[14] < LOOK_AGAIN || f[14] >= PhotoQuality.MIN_FACE_CONFIDENCE) continue;
                float[] g = closer(net, argb, w, h, f);
                if (g != null && g[14] > f[14]) out.set(i, g);
            }
        // two candidates that the second look put on the same face: keep the better one
        for (int i = 0; i < out.size(); i++)
            for (int j = out.size() - 1; j > i; j--)
                if (FaceNet.iou(out.get(i), out.get(j)) > 0.3) { if (out.get(j)[14] > out.get(i)[14]) out.set(i, out.get(j)); out.remove(j); }
        float[] o = new float[out.size() * F];
        for (int i = 0; i < out.size(); i++) {
            float[] f = out.get(i);
            // OpenCV's "right eye" (subject's right) is the eye on the image's left
            float x1 = f[4], y1 = f[5], x2 = f[6], y2 = f[7], m1x = f[10], m1y = f[11], m2x = f[12], m2y = f[13];
            if (x1 > x2) {
                float t = x1; x1 = x2; x2 = t; t = y1; y1 = y2; y2 = t;
                t = m1x; m1x = m2x; m2x = t; t = m1y; m1y = m2y; m2y = t;
            }
            o[i * F] = (x1 + x2) / 2; o[i * F + 1] = (y1 + y2) / 2; o[i * F + 2] = (float) Math.hypot(x2 - x1, y2 - y1); o[i * F + 3] = f[14];
            o[i * F + 4] = x1; o[i * F + 5] = y1; o[i * F + 6] = x2; o[i * F + 7] = y2;
            o[i * F + 8] = f[8]; o[i * F + 9] = f[9]; o[i * F + 10] = m1x; o[i * F + 11] = m1y; o[i * F + 12] = m2x; o[i * F + 13] = m2y;
        }
        return o;
    }

    /**
     * Whether face i (at offset i) is cut off by the edge of a w x h picture: its box, estimated from the eyes (about
     * 2.5 eye distances wide; from 1.3 above the eyes to 1.9 below), reaches past the frame by more than a quarter of
     * the eye distance. A face only partly in the picture: someone at the side of a group, or a shot taken by mistake.
     */
    public static boolean cutOff(float[] f, int i, double w, double h) {
        double cx = f[i], cy = f[i + 1], d = f[i + 2], m = 0.25 * d;
        return cx - 1.25 * d < -m || cx + 1.25 * d > w + m || cy - 1.3 * d < -m || cy + 1.9 * d > h + m;
    }

    /**
     * A counted face scoring below this is not sure: on a small copy the detector can take a shirt collar and a label
     * for a face (0.72). The scan counts it only if the bigger copy finds it too (confirm), and not when Mirage looked
     * and named nobody (dropUnsure). Clear faces always count.
     */
    public static final float SURE = 0.8f;

    /** Whether face i (at offset i) counts: over the bar and big enough (eyes at least 6 px apart), as in count(). */
    public static boolean counted(float[] f, int i) { return f[i + 3] >= PhotoQuality.MIN_FACE_CONFIDENCE && f[i + 2] >= 6; }

    /** Counted faces that are not sure (below SURE). */
    public static int unsure(float[] f) {
        int n = 0;
        for (int i = 0; i + F - 1 < f.length; i += F) if (counted(f, i) && f[i + 3] < SURE) n++;
        return n;
    }

    /** Counted faces cut off by the edge of a w x h picture (cutOff). */
    public static int cutOffCount(float[] f, double w, double h) {
        int n = 0;
        for (int i = 0; i + F - 1 < f.length; i += F) if (counted(f, i) && cutOff(f, i, w, h)) n++;
        return n;
    }

    /**
     * Unsure faces of a small copy checked against the faces found on a bigger copy (big, in its own pixels; kx, ky
     * take them to the small copy's): one the bigger copy finds too (a face over the bar within one eye distance)
     * keeps the better score; one it does not find drops below the bar and is not counted. Sure faces are kept as they are.
     */
    public static float[] confirm(float[] small, float[] big, double kx, double ky) {
        float[] out = small.clone();
        for (int i = 0; i + F - 1 < small.length; i += F) {
            if (!counted(small, i) || small[i + 3] >= SURE) continue;
            float best = 0;
            for (int j = 0; j + F - 1 < big.length; j += F) {
                double dx = big[j] * kx - small[i], dy = big[j + 1] * ky - small[i + 1];
                if (Math.hypot(dx, dy) <= Math.max(small[i + 2], big[j + 2] * kx)) best = Math.max(best, big[j + 3]);
            }
            out[i + 3] = best >= PhotoQuality.MIN_FACE_CONFIDENCE ? Math.max(small[i + 3], best) : Math.min(small[i + 3], best);
        }
        return out;
    }

    /**
     * Mirage looked and named nobody (people: its count of people named with a good score): when every counted face
     * is an unsure one, nobody is in the picture (a price tag, a pattern), and the picture is no longer a photo of people.
     */
    public static void dropUnsure(FileItem f, int people) {
        if (people != 0 || f.faces <= 0 || f.facesUnsure < f.faces) return;
        f.faces = 0; f.facesUnsure = 0; f.faceEdge = 0;
        f.eyeFaces = -1; f.eyesOpen = -1; f.smiling = -1; f.looking = -1; f.faceSize = -1;
        if (PhotoCategory.PEOPLE.equals(f.category)) f.category = PhotoCategory.PHOTO;
        if (PhotoCategory.PEOPLE.equals(f.v2Category)) f.v2Category = PhotoCategory.PHOTO;
    }

    /** Whether face i (at offset i) has nose and mouth positions. */
    public static boolean hasMouth(float[] f, int i) { return i + F <= f.length && !Float.isNaN(f[i + 10]) && !Float.isNaN(f[i + 12]) && !Float.isNaN(f[i + 8]); }

    /** OpenCV's 15 numbers scaled by (fx, fy) and moved by (ox, oy). */
    static float[] map(float[] f, double fx, double fy, double ox, double oy) {
        float[] g = f.clone();
        for (int k = 0; k < 14; k += 2) { g[k] = (float) (f[k] * fx + (k == 2 ? 0 : ox)); g[k + 1] = (float) (f[k + 1] * fy + (k == 2 ? 0 : oy)); }
        return g;
    }

    /** The face at f, looked at on a crop two box-sizes wide around it; null if the crop shows no face there. */
    static float[] closer(FaceNet net, int[] argb, int w, int h, float[] f) {
        double cx = f[0] + f[2] / 2, cy = f[1] + f[3] / 2, side = CROP_BOXES * Math.max(f[2], f[3]);
        int x0 = (int) Math.max(0, Math.round(cx - side / 2)), y0 = (int) Math.max(0, Math.round(cy - side / 2));
        int x1 = (int) Math.min(w, Math.round(cx + side / 2)), y1 = (int) Math.min(h, Math.round(cy + side / 2));
        int cw = x1 - x0, ch = y1 - y0;
        if (cw < 32 || ch < 32) return null;
        int[] crop = new int[cw * ch];
        for (int y = 0; y < ch; y++) System.arraycopy(argb, (y0 + y) * w + x0, crop, y * cw, cw);
        double s = Math.min(1.0, CROP_EDGE / (double) Math.max(cw, ch));
        int sw = Math.max(1, (int) Math.round(cw * s)), sh = Math.max(1, (int) Math.round(ch * s));
        int[] px = s >= 1.0 ? crop : Sorter.shrink(crop, cw, ch, sw, sh);
        float[] best = null;
        for (float[] g : net.detect(px, sw, sh, 0.3f, 0.3f)) {
            float[] m = map(g, cw / (double) sw, ch / (double) sh, x0, y0);
            double gx = m[0] + m[2] / 2, gy = m[1] + m[3] / 2;
            if (Math.abs(gx - cx) > f[2] / 2 || Math.abs(gy - cy) > f[3] / 2) continue;      // a different face in the crop
            if (best == null || m[14] > best[14]) best = m;
        }
        return best;
    }

    /** From a detector that only gives the point between the eyes and their distance (eyes assumed level). */
    public static float[] fromMidpoints(float[] four) {
        int n = four.length / 4;
        float[] o = new float[n * F];
        for (int i = 0; i < n; i++) {
            float mx = four[i * 4], my = four[i * 4 + 1], d = four[i * 4 + 2];
            o[i * F] = mx; o[i * F + 1] = my; o[i * F + 2] = d; o[i * F + 3] = four[i * 4 + 3];
            o[i * F + 4] = mx - d / 2; o[i * F + 5] = my; o[i * F + 6] = mx + d / 2; o[i * F + 7] = my;
            for (int k = 8; k < F; k++) o[i * F + k] = Float.NaN;
        }
        return o;
    }

    /** Faces that count: score >= PhotoQuality.MIN_FACE_CONFIDENCE and eyes at least 6 px apart. */
    public static int count(float[] f) {
        if (f == null) return -1;
        int n = 0;
        for (int i = 0; i + F - 1 < f.length; i += F) if (f[i + 3] >= PhotoQuality.MIN_FACE_CONFIDENCE && f[i + 2] >= 6) n++;
        return n;
    }
}
