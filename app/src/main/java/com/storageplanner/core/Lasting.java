package com.storageplanner.core;

/**
 * Why a file can never be made smaller, as far as this version can tell: set by the tools where they find it, so the plan
 * stops suggesting it (Settled). Everything else that stops a copy (no space, no memory, an error, a copy that is
 * already there, a stop) may be different next time and is not one of these.
 */
public enum Lasting {
    /** A Motion Photo, or a picture with a gain map, a depth map or a second picture in it: a copy would lose that. */
    EXTRAS("a Motion Photo or a photo with extra layers a copy would lose"),
    /** Every way of saving it was tried, and none looks the same as the original. */
    LOOKS("a smaller copy would not look the same"),
    /** Already in a small format, or a copy would save too little. */
    SMALL("already about as small as it can be"),
    /** Slow motion, high speed, HDR, or a video with tracks and data a copy would lose. */
    VIDEO("slow motion, HDR or another kind of video a smaller copy would change"),
    /** The app has no way to make music smaller. */
    MUSIC("making music smaller is not available");

    /** In plain words, for the clean-up's summary and the history. */
    public final String words;
    Lasting(String words) { this.words = words; }
}
