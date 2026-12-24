package com.storageplanner.app;

import android.content.Context;
import android.content.Intent;
import android.media.MediaScannerConnection;

import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Piles;
import com.storageplanner.core.Tags;
import com.storageplanner.core.Techniques;
import com.storageplanner.tools.CopyPaths;
import com.storageplanner.tools.ImageCompressor;
import com.storageplanner.tools.VideoCompressor;
import com.storageplanner.tools.VideoLevel;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Carries out the reviewed part of the plan (Clean up now):
 * 1. Making smaller: each file to make smaller gets a checked copy next to it, named NAME_sp.ext (sp: Storage Planner),
 *    with the original's date (in the background service, one file at a time, stoppable between files).
 * 2. The Recycle bin: the files to remove, and the originals of the copies made, go to Android's Recycle bin in one
 *    request (Android asks you to confirm; everything can be restored for 30 days).
 * 3. History: each file's outcome is kept (HistoryStore) for the summary, "See what changed" and the search.
 * A file that changed since the analysis (size or date) is left alone. Nothing is deleted outright, ever.
 */
final class CleanupRun {
    private CleanupRun() {}

    /** The suffix of a smaller copy's name: IMG_1.jpg -> IMG_1_sp.heic. */
    static final String SUFFIX = "_sp";

    static final class Item {
        final FileItem f;
        final boolean smaller;         // make smaller (else remove)
        final String technique, why, pile;
        String copy;                   // the smaller copy, once made
        long copySize;
        String skipped;                // why it was not made smaller
        HistoryStore.Record record;    // the copy's history line (status COPY until the original is in the bin)
        Item(FinalPlan.Entry e) {
            f = e.file;
            smaller = FinalPlan.COMPRESS.equals(e.action);
            technique = e.option != null ? e.option.technique : e.reason();
            why = Piles.why(e);
            String p = Piles.of(e);
            pile = p == null ? "" : Piles.title(p);
        }
    }

    /** idle, copies (making smaller copies), bin (waiting for the Recycle bin step), done. */
    static final String IDLE = "idle", COPIES = "copies", BIN = "bin", DONE = "done";

    static volatile String phase = IDLE;
    static volatile boolean stop;
    static volatile int copiesDone, copiesTotal;
    static volatile long copySaved;
    static volatile String current;
    static String run;                                       // this clean-up's id (its start time)
    static final List<Item> items = new ArrayList<Item>();
    /** The summary, once done. */
    static int removed, madeSmaller, copiesKept, notSmaller, notListed;
    static String binError;                                          // what Android said when it refused, if it did
    static long freed;
    static boolean declined;
    static final List<String> reasons = new ArrayList<String>();     // why files were not made smaller (a few)

    private static boolean binAsked;                                 // the bin step runs once per clean-up

    static boolean busy() { return COPIES.equals(phase) || BIN.equals(phase); }

    /** Starts the clean-up of these (reviewed) entries and shows its screen. */
    static void start(MainActivity a, List<FinalPlan.Entry> ready) {
        if (busy()) { a.push(new CleaningScreen(a)); return; }
        items.clear(); reasons.clear();
        removed = madeSmaller = copiesKept = notSmaller = notListed = 0; freed = 0; declined = false; binError = null;
        copiesDone = 0; copySaved = 0; current = null; stop = false; binAsked = false;
        run = String.valueOf(System.currentTimeMillis());
        int n = 0;
        for (FinalPlan.Entry e : ready) {
            if (FinalPlan.KEEP.equals(e.action)) continue;
            Item it = new Item(e);
            items.add(it);
            if (it.smaller) n++;
        }
        copiesTotal = n;
        a.push(new CleaningScreen(a));
        if (n > 0) {
            phase = COPIES;
            Intent i = new Intent(a, AnalysisService.class).setAction(AnalysisService.ACTION_CLEANUP);
            a.startForegroundService(i);
        } else {
            phase = BIN;
            toBin(a);
        }
    }

    // ------------------------------------------------------------------ 1. smaller copies (service worker thread)
    interface Progress { void update(); }

    static void copies(Context c, Progress p) {
        Map<String, Integer> hints = new HashMap<String, Integer>();
        File work = new File(c.getNoBackupFilesDir(), "cleanup-work");
        work.mkdirs();
        List<Item> l = new ArrayList<Item>(items);
        for (Item it : l) {
            if (!it.smaller) continue;
            if (stop) { it.skipped = "stopped before it was its turn"; continue; }
            current = it.f.name();
            p.update();
            try { copy(c, it, hints, work); }
            catch (Throwable t) { it.skipped = "could not be made smaller (" + t.getClass().getSimpleName() + ")"; }
            if (it.skipped != null) LabLog.line(c, "Clean up: " + it.f.name() + " not made smaller: " + it.skipped);
            copiesDone++;
            if (it.copy != null) copySaved += Math.max(0, it.f.size - it.copySize);
            p.update();
        }
        current = null;
    }

    private static void copy(Context c, Item it, Map<String, Integer> hints, File work) {
        File src = new File(it.f.abs);
        if (!TestMode.allows(it.f.abs)) { it.skipped = "it is outside the test folder (test mode)"; return; }
        if (!src.isFile()) { it.skipped = "no longer on the phone"; return; }
        if (src.length() != it.f.size || Math.abs(src.lastModified() - it.f.mtime) > 2000) { it.skipped = "it changed since the analysis"; return; }
        String base = CopyPaths.base(src.getPath()) + SUFFIX;
        String kind = Tags.kind(it.f);
        String out = null;
        long after = 0;
        if (Tags.VIDEO.equals(kind)) {
            if (src.getParentFile() == null || src.getParentFile().getUsableSpace() < 2 * it.f.size + (200L << 20)) {
                it.skipped = "not enough free space to make the copy"; return;
            }
            File o = new File(base + ".mp4");
            VideoCompressor.Outcome r = VideoCompressor.compress(src, VideoLevel.HIGH, o, new File(work, "video"));
            if (!r.ok) { it.skipped = r.skipped != null ? r.skipped : "the copy did not pass its checks"; return; }
            out = r.output; after = r.after;
        } else if (Tags.IMAGE.equals(kind)) {
            ImageCompressor.Kind k = Techniques.SCREENSHOTS.equals(it.technique) || "png".equals(it.f.type) ? ImageCompressor.Kind.LOSSLESS : ImageCompressor.Kind.PHOTO;
            if (!ImageCompressor.available(k)) { it.skipped = ImageCompressor.unavailableReason(k); return; }
            ImageCompressor.Outcome r = ImageCompressor.compress(src, k, base, hints, new File(work, "image"));
            if (!r.ok) { it.skipped = r.skipped != null ? r.skipped : "the copy did not pass its checks"; return; }
            out = r.output; after = r.after;
        } else if (Tags.DOCUMENT.equals(kind) && "pdf".equals(it.f.type)) {
            if (src.getParentFile() == null || src.getParentFile().getUsableSpace() < it.f.size + (100L << 20)) {
                it.skipped = "not enough free space to make the copy"; return;
            }
            com.storageplanner.tools.PdfShrinker.Outcome r = com.storageplanner.tools.PdfShrinker.shrink(src, new File(base + ".pdf"));
            for (String line : r.trace) LabLog.line(c, "Clean up: " + it.f.name() + ": " + line);
            if (!r.ok) { it.skipped = r.skipped != null ? r.skipped : "the copy did not pass its checks"; return; }
            out = r.output; after = r.after;
        } else {
            it.skipped = "making music smaller is not available yet"; return;
        }
        File copy = out == null ? null : new File(out);
        if (copy == null || !copy.isFile() || copy.length() <= 0) { it.skipped = "the copy is missing"; return; }
        it.copy = out;
        it.copySize = after > 0 ? after : copy.length();
        MediaScannerConnection.scanFile(c.getApplicationContext(), new String[]{out}, null, null);
        // in the history at once: if the app is closed before the bin step, the copy is still found
        HistoryStore.Record r = record(it, HistoryStore.COPY);
        it.record = r;
        final Context app = c.getApplicationContext();
        final HistoryStore.Record fr = r;
        AnalysisState.UI.post(new Runnable() { public void run() { HistoryStore.add(app, fr); } });
    }

    private static HistoryStore.Record record(Item it, String status) {
        HistoryStore.Record r = new HistoryStore.Record();
        r.time = System.currentTimeMillis(); r.run = run; r.status = status; r.name = it.f.name(); r.path = it.f.abs; r.size = it.f.size;
        r.copy = it.copy; r.copySize = it.copySize; r.why = it.why; r.pile = it.pile;
        return r;
    }

    /** Main thread, from the service: the copies are made; on to the bin step when the clean-up screen is open. */
    static void copiesFinished() {
        phase = BIN;
        for (Item it : items) if (it.smaller && it.copy == null) {
            notSmaller++;
            String why = plain(it.skipped);
            if (why != null && reasons.size() < 6 && !reasons.contains(why)) reasons.add(why);
        }
        // a file that could not be made smaller is kept as it is, so the plan does not suggest it again
        MainActivity m = MainActivity.current;
        if (m != null) {
            List<FinalPlan.Entry> keep = new ArrayList<FinalPlan.Entry>();
            for (Item it : items) if (it.smaller && it.copy == null && !"you stopped before its turn".equals(plain(it.skipped))) {
                FinalPlan.Entry e = PlanStore.entry(m, it.f.rel);
                if (e != null) keep.add(e);
            }
            if (!keep.isEmpty()) PlanStore.set(m, keep, FinalPlan.KEEP, false);   // the app's doing, not yours: teaches nothing
        }
        MainActivity.planChanged();          // the clean-up screen, if open, asks for the bin step (once)
    }

    /** The tool's reason in plain words (its details are in the log). */
    static String plain(String why) {
        if (why == null) return null;
        String w = why.toLowerCase(java.util.Locale.ROOT);
        if (w.contains("frames a second") || w.contains("slow motion") || w.contains("fps")) return "slow-motion or high-speed video, which a smaller copy cannot keep looking the same";
        if (w.contains("hdr") || w.contains("10-bit")) return "HDR video, which a smaller copy cannot keep looking the same";
        if (w.contains("ssim") || w.contains("psnr") || w.contains("target") || w.contains("did not pass")) return "a smaller copy would not look the same";
        if (w.contains("already") && (w.contains("small") || w.contains("saving"))) return "already about as small as it can be";
        if (w.contains("motion photo") || w.contains("gain map") || w.contains("depth")) return "a Motion Photo or a photo with extra layers a copy would lose";
        if (w.contains("space")) return "not enough free space for the copy";
        if (w.contains("changed")) return "it changed since the analysis";
        if (w.contains("no longer")) return "no longer on the phone";
        if (w.contains("music")) return "making music smaller is not available yet";
        if (w.contains("stopped")) return "you stopped before its turn";
        return "the smaller copy did not pass its checks";
    }

    // ------------------------------------------------------------------ 2. the Recycle bin (main thread)
    static int binCount() {
        int n = 0;
        for (Item it : items) if (!it.smaller || it.copy != null) n++;
        return n;
    }

    static void toBin(final MainActivity a) {
        if (binAsked || !BIN.equals(phase)) return;
        binAsked = true;
        List<FileItem> files = new ArrayList<FileItem>();
        for (Item it : items) if (!it.smaller || it.copy != null) files.add(it.f);
        if (files.isEmpty()) { finished(a, new java.util.HashSet<String>(), 0, false); return; }
        TrashAction.start(a, files, new TrashAction.Done() {
            public void finished(Set<String> moved, int notIndexed, boolean no) { CleanupRun.finished(a, moved, notIndexed, no); }
        });
    }

    private static void finished(MainActivity a, Set<String> moved, int notIndexed, boolean no) {
        declined = no;
        notListed = notIndexed;
        binError = TrashAction.lastError;
        for (Item it : items) {
            boolean inBin = moved.contains(it.f.abs);
            if (it.smaller) {
                if (it.copy == null) continue;
                if (inBin) {
                    madeSmaller++; freed += Math.max(0, it.f.size - it.copySize);
                    if (it.record != null) { it.record.status = HistoryStore.SMALLER; it.record.time = System.currentTimeMillis(); it.record.binPath = binPath(it.f.abs); }
                } else copiesKept++;
            } else if (inBin) {
                removed++; freed += it.f.size;
                HistoryStore.Record r = record(it, HistoryStore.REMOVED);
                r.binPath = binPath(it.f.abs);
                HistoryStore.all(a).add(0, r);
            }
        }
        HistoryStore.save(a);
        phase = DONE;
        PlanStore.setFinalized(a, true);
        MainActivity.planChanged();
    }

    /** Where Android put a file in the bin: ".trashed-<time>-NAME" in the same folder (the newest such), or null. */
    static String binPath(String abs) {
        try {
            File f = new File(abs), dir = f.getParentFile();
            if (dir == null) return null;
            final String end = "-" + f.getName();
            File best = null;
            File[] l = dir.listFiles();
            if (l != null) for (File k : l)
                if (k.getName().startsWith(".trashed-") && k.getName().endsWith(end) && (best == null || k.lastModified() > best.lastModified())) best = k;
            return best == null ? null : best.getAbsolutePath();
        } catch (Throwable t) { return null; }
    }
}
