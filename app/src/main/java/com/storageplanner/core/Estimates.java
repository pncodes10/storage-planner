package com.storageplanner.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * How much smaller files get. The fixed values come from the research prototype, made conservative for phone hardware
 * encoders. At the start of an analysis the app replaces those for pictures with what it MEASURED on some of the user's
 * own (app/Calibrator, core/Savings); one object goes through the whole analysis and is saved with its results.
 */
public final class Estimates {
    /** A smaller copy that saves less than this isn't kept by a clean-up, and a kind of picture that saves less isn't suggested. */
    public static final double MIN_SAVING = 0.10;

    /** The kinds of picture that are measured. */
    public enum Kind {
        PHOTO("photos"), CHAT("chat images"), SCREENSHOT("screenshots");
        public final String many;
        Kind(String m) { many = m; }
    }

    // fraction of size saved
    public double cameraPhoto = 0.45;     // prototype: 62% median with x265 HEIC on real photos
    public double chatImage = 0.25;       // prototype: 41% (WhatsApp images, already q~75)
    public double screenshotLossless = 0.25; // prototype: 28% lossless WebP
    public String photoSource = DEFAULT, chatSource = DEFAULT, screenshotSource = DEFAULT;

    /*
     * The sources are also how a value is known again after saving: "default estimate" is a fixed one, "measured over ..."
     * one measured as it is now (the sum of many pictures). Anything else ("measured 2% on 6 ...") comes from 4.6.1 or
     * earlier, the middle of a few pictures: it is shown as it was, and nothing is left out of the plan because of it.
     */
    private static final String DEFAULT = "default estimate", MEASURED = "measured over ";

    public double of(Kind k) { return k == Kind.PHOTO ? cameraPhoto : k == Kind.CHAT ? chatImage : screenshotLossless; }

    private String source(Kind k) { return k == Kind.PHOTO ? photoSource : k == Kind.CHAT ? chatSource : screenshotSource; }

    /** Sets what n pictures of this kind showed: share of their bytes a clean-up would save. */
    public void measured(Kind k, double share, int n) {
        set(k, share, MEASURED + n + " of your " + k.many + ": " + (int) Math.floor(100 * share + 1e-9) + "% smaller"
                + (k == Kind.SCREENSHOT ? ", pixel-identical" : " as WebP"));
    }

    /** Takes over what another analysis measured this way; the rest stays as it is. */
    public void take(Estimates e) {
        if (e != null) for (Kind k : Kind.values()) if (e.measured(k) > 0) set(k, e.of(k), e.source(k));
    }

    /** For an analysis that was stopped: a kind it didn't measure shows what the last one had for it, however that was measured. */
    public void fill(Estimates e) {
        if (e != null) for (Kind k : Kind.values()) if (measured(k) == 0 && !DEFAULT.equals(e.source(k))) set(k, e.of(k), e.source(k));
    }

    private void set(Kind k, double v, String source) {
        if (k == Kind.PHOTO) { cameraPhoto = v; photoSource = source; }
        else if (k == Kind.CHAT) { chatImage = v; chatSource = source; }
        else { screenshotLossless = v; screenshotSource = source; }
    }

    /** On how many pictures this kind was measured, as it is measured now; 0: it wasn't. */
    public int measured(Kind k) {
        String s = source(k);
        if (s == null || !s.startsWith(MEASURED)) return 0;
        int end = s.indexOf(' ', MEASURED.length());
        try { return Integer.parseInt(s.substring(MEASURED.length(), end < 0 ? s.length() : end)); } catch (NumberFormatException e) { return 0; }
    }

    /** False when pictures of this kind were measured to save too little to suggest making them smaller. You can still choose it. */
    public boolean worth(Kind k) { return measured(k) == 0 || of(k) >= MIN_SAVING; }

    /** What to know about the numbers for making files smaller: one or two sentences for the plan. */
    public String says() {
        List<Kind> little = new ArrayList<Kind>();
        Kind known = null;
        boolean fixed = true;                                       // nothing was measured, not by an older version either
        for (Kind k : Kind.values()) {
            fixed &= DEFAULT.equals(source(k));
            if (!worth(k)) little.add(k); else if (known == null && measured(k) > 0) known = k;
        }
        StringBuilder b = new StringBuilder();
        if (known != null) b.append("How much smaller ").append(known.many).append(" get was measured on ").append(num(measured(known))).append(" of yours. For videos and PDFs it is an estimate.");
        else if (!little.isEmpty()) b.append("How much smaller videos and PDFs get is an estimate.");
        else b.append(fixed ? "Compressing is an estimate, not measured on your photos yet." : "Compressing is an estimate.");
        if (little.isEmpty()) return b.toString();
        b.append(" Your ");
        for (int i = 0; i < little.size(); i++)
            b.append(i == 0 ? "" : i == little.size() - 1 ? " and " : ", ").append(little.get(i).many).append(" (measured on ").append(num(measured(little.get(i)))).append(")");
        return b.append(" would get less than ").append(Math.round(100 * MIN_SAVING)).append("% smaller, so making them smaller isn't suggested.").toString();
    }

    private static String num(int n) { return String.format(Locale.US, "%,d", n); }

    /** Share a scanned PDF saves when its pages are saved again at 200 dpi (phone scans are 300-600 dpi, high-quality JPEG). */
    public double pdfScan = 0.6;

    /** Video: H.264 at high bits-per-pixel re-encodes well; already-efficient codecs do not. */
    public double video(FileItem f) {
        if (f.vcodec == null || f.bitrate <= 0 || f.width <= 0 || f.height <= 0) return 0;
        String c = f.vcodec.toLowerCase();
        if (!(c.contains("avc") || c.contains("h264") || c.contains("mp4v") || c.contains("3gpp"))) return 0;
        if (f.fps > 61) return 0;        // slow motion or high speed: the video tool cannot keep it looking the same (VideoSearch refuses it)
        double fps = f.fps > 1 && f.fps < 241 ? f.fps : 30.0;           // the real frame rate when the video says, else 30
        double bppf = f.bitrate / ((double) f.width * f.height * fps);  // bits per pixel per frame
        if (bppf >= 0.12) return 0.45;   // phone camera H.264 (~17 Mbps @1080p = 0.27)
        if (bppf >= 0.06) return 0.25;
        return 0;                        // already low bitrate (chat video, streaming downloads)
    }

    /** Music above 256 kbps -> 128 kbps Opus/AAC. */
    public double music(FileItem f) {
        if (f.bitrate < 256000) return 0;
        return 1.0 - 128000.0 / f.bitrate;
    }

    /** Only re-encode photos that are not already heavily compressed (bits per pixel). */
    public static double bpp(FileItem f) {
        if (f.width <= 0 || f.height <= 0) return 0;
        return f.size * 8.0 / ((double) f.width * f.height);
    }
}
