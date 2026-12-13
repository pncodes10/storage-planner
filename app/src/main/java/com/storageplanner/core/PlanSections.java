package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The plan of one file type split into sections, one per reason ("Duplicates", "Similar shots", "Smaller photos"...),
 * so a screen can show one reason at a time. Pure Java: nothing here changes a file or the stored plan.
 */
public final class PlanSections {
    private PlanSections() {}

    /** The section of the files that are kept and that no rule suggests anything for (or that are kept now). */
    public static final String KEPT = "@kept";

    public static final String SAFE = "safe", LOOK = "look", SMALLER = "smaller", OWN = "own";
    public static final String[] BANDS = {SAFE, LOOK, SMALLER, OWN};

    /**
     * The section an entry belongs to: the rule's reason when a rule suggests something (so an unticked file stays in
     * its section); else why you or the learner chose its action; else {@link #KEPT}.
     */
    public static String section(FinalPlan.Entry e) {
        if (e.suggested != null && !FinalPlan.KEEP.equals(e.suggestedAction)) return e.suggested.technique;
        if (!FinalPlan.KEEP.equals(e.action)) return FinalPlan.group(e, e.action);
        return KEPT;
    }

    /** One section of a type. */
    public static final class Section {
        public final String key;
        public String action;                                       // what the section does: delete or compress
        public String band;                                         // safe, look, smaller or own
        public final List<FinalPlan.Entry> entries = new ArrayList<FinalPlan.Entry>();
        public int done;                                            // entries whose final action is the section's action
        public long bytes;                                          // size of all its files
        public long saved;                                          // what the done entries free
        public long potential;                                      // what all of them would free

        Section(String key) { this.key = key; }
    }

    /** The action sections of a type (not the kept files), ordered by band and then by what they could free. */
    public static List<Section> sections(List<FinalPlan.Entry> all, String type) {
        Map<String, Section> by = new LinkedHashMap<String, Section>();
        Map<String, Map<String, Integer>> votes = new HashMap<String, Map<String, Integer>>();
        Map<String, Boolean> rule = new HashMap<String, Boolean>();
        Map<String, Boolean> safe = new HashMap<String, Boolean>();
        for (FinalPlan.Entry e : all) {
            if (type != null && !type.equals(e.type)) continue;
            String k = section(e);
            if (KEPT.equals(k)) continue;
            Section s = by.get(k);
            if (s == null) { by.put(k, s = new Section(k)); votes.put(k, new HashMap<String, Integer>()); }
            boolean byRule = e.suggested != null && !FinalPlan.KEEP.equals(e.suggestedAction);
            rule.put(k, byRule);
            String act = byRule ? e.suggestedAction : e.action;
            Map<String, Integer> v = votes.get(k);
            Integer n = v.get(act);
            v.put(act, n == null ? 1 : n + 1);
            if (byRule && e.suggested.risk > Option.R1) safe.put(k, Boolean.FALSE);
            else if (!safe.containsKey(k)) safe.put(k, Boolean.TRUE);
            s.entries.add(e);
            s.bytes += e.file.size;
            s.potential += byRule ? e.suggested.saved : e.saved();
        }
        List<Section> out = new ArrayList<Section>(by.values());
        for (Section s : out) {
            String best = FinalPlan.DELETE; int bn = -1;
            for (String a : new String[]{FinalPlan.DELETE, FinalPlan.COMPRESS}) {
                Integer n = votes.get(s.key).get(a);
                if (n != null && n > bn) { bn = n; best = a; }
            }
            s.action = best;
            for (FinalPlan.Entry e : s.entries) if (best.equals(e.action)) { s.done++; s.saved += e.saved(); }
            s.band = bandOf(s.key, best, Boolean.TRUE.equals(rule.get(s.key)), Boolean.TRUE.equals(safe.get(s.key)));
        }
        Collections.sort(out, new Comparator<Section>() {
            public int compare(Section x, Section y) {
                int c = bandIndex(x.band) - bandIndex(y.band);
                if (c != 0) return c;
                c = Long.compare(y.potential, x.potential);
                return c != 0 ? c : x.key.compareTo(y.key);
            }
        });
        return out;
    }

    private static int bandIndex(String b) {
        for (int i = 0; i < BANDS.length; i++) if (BANDS[i].equals(b)) return i;
        return BANDS.length;
    }

    private static String bandOf(String key, String action, boolean byRule, boolean allLowRisk) {
        if (!byRule) return OWN;
        String fixed = BAND.get(key);
        if (fixed != null) return fixed;
        if (FinalPlan.COMPRESS.equals(action)) return SMALLER;
        return allLowRisk ? SAFE : LOOK;
    }

    /** The files of one section of a type, biggest first ({@link #KEPT}: the kept files, grouped as in FinalPlan.tab). */
    public static List<FinalPlan.Entry> entries(List<FinalPlan.Entry> all, String type, String key) {
        if (KEPT.equals(key)) return FinalPlan.tab(all, type, FinalPlan.KEEP);
        List<FinalPlan.Entry> out = new ArrayList<FinalPlan.Entry>();
        for (FinalPlan.Entry e : all) {
            if (type != null && !type.equals(e.type)) continue;
            if (key.equals(section(e))) out.add(e);
        }
        Collections.sort(out, new Comparator<FinalPlan.Entry>() {
            public int compare(FinalPlan.Entry x, FinalPlan.Entry y) { return Long.compare(y.file.size, x.file.size); }
        });
        return out;
    }

    /** What the section does with its files (delete or compress), or keep for {@link #KEPT}. */
    public static String actionOf(List<FinalPlan.Entry> all, String type, String key) {
        if (KEPT.equals(key)) return FinalPlan.KEEP;
        for (Section s : sections(all, type)) if (s.key.equals(key)) return s.action;
        return FinalPlan.DELETE;
    }

    // ------------------------------------------------------------------ words
    private static final Map<String, String[]> WORDS = new HashMap<String, String[]>();     // key -> {title, blurb}
    private static final Map<String, String> BAND = new HashMap<String, String>();

    private static void w(String key, String band, String title, String blurb) {
        WORDS.put(key, new String[]{title, blurb});
        if (band != null) BAND.put(key, band);
    }

    static {
        w(Techniques.DUPLICATES, SAFE, "Duplicates", "Exact copies of the same file; one copy is always kept.");
        w(Techniques.SENT, SAFE, "Sent on WhatsApp", "Smaller copies WhatsApp made of photos you sent; the originals stay.");
        w(Techniques.INSTALLED_APK, SAFE, "Installers you've used", "Setup files for apps that are already installed.");
        w(Techniques.WA_BACKUP, SAFE, "Old WhatsApp backups", "Older chat backups; WhatsApp keeps the newest.");
        w(Techniques.JUNK, SAFE, "Leftover junk", null);
        w(Techniques.CACHE, SAFE, "App caches", null);
        w(Techniques.TRASH, SAFE, "Already deleted", null);
        w(Techniques.TELEGRAM, SAFE, "Telegram downloads", null);
        w(Techniques.BURSTS, LOOK, "Similar shots", "Photos taken seconds apart that look almost the same. The best one is kept.");
        w(Techniques.BLURRY, LOOK, "Blurry photos", "Much softer than your other photos. Some may be on purpose.");
        w(Techniques.ACCIDENTAL, LOOK, "Accidental shots", "Very dark, covered or shaky shots, usually by mistake.");
        w(Techniques.ACCIDENTAL_CLIPS, LOOK, "Clips taken by mistake", "Very short, dark or shaky clips with nobody in them.");
        w(Techniques.OTP_SHOTS, LOOK, "One-time code screenshots", "Login codes stop working within minutes.");
        w(Techniques.OLD_PAYMENTS, LOOK, "Old payment screenshots", "Payment confirmations older than 3 months.");
        w(Techniques.EXPIRED_TICKETS, LOOK, "Past tickets", "Tickets for trips and shows that are over.");
        w(Techniques.GREETINGS, LOOK, "Greeting images", "Good-morning and festival images from chats.");
        w(Techniques.FORWARDS, LOOK, "Memes and forwards", "Memes and posters received in chats, over a week old.");
        w(Techniques.FORWARD_VIDEOS, LOOK, "Old forwarded videos", "Videos forwarded to you in chats.");
        w(Techniques.REFERENCE, LOOK, "Photos to remember something", "Signs, labels and screens snapped months ago.");
        w(Techniques.OLD_DOWNLOADS, LOOK, "Old downloads", "Not opened for 6+ months, or installers for removed apps.");
        w(Techniques.PDF_TICKETS, LOOK, "Past tickets (PDF)", null);
        w(Techniques.PDF_PAYMENTS, LOOK, "Old receipts and bills", null);
        w(Techniques.PDF_CODES, LOOK, "Old code PDFs", null);
        w(Techniques.PDF_LARGE_READING, LOOK, "Big books and manuals", null);
        w(Techniques.PDF_LARGE_OLD, LOOK, "Big old PDFs", null);
        w(Techniques.PICKED, LOOK, "Pictures you picked", "Pictures you chose to delete while browsing.");
        w(Techniques.PHOTOS, SMALLER, "Smaller photos", "Saved in a modern format that looks the same and takes less space.");
        w(Techniques.CHAT_IMAGES, SMALLER, "Smaller chat images", "Same look, less space.");
        w(Techniques.SCREENSHOTS, SMALLER, "Smaller screenshots", "The same pixels in a smaller file.");
        w(Techniques.VIDEOS, SMALLER, "Smaller videos", "Same look at about half the size.");
        w(Techniques.MUSIC, SMALLER, "Smaller music", "128 kbps sounds the same to most people.");
        w(Techniques.PDF_SCANS, SMALLER, "Smaller scanned PDFs", null);
        w(Techniques.PDF_PICTURES, SMALLER, "Smaller picture PDFs", null);
        w("You chose to delete", OWN, "Your picks to delete", "Files you chose yourself.");
        w("You chose to compress", OWN, "Your picks to compress", "Files you chose yourself.");
        w(FinalPlan.MODEL_DELETE, OWN, "Suggested from your habits", "The app learned this from your past choices.");
        w(FinalPlan.MODEL_COMPRESS, OWN, "Suggested from your habits", "The app learned this from your past choices.");
        w(FinalPlan.LEARNED_COMPRESS, OWN, "Compress instead (learned)", "You usually compress these rather than delete.");
    }

    /** Friendly title of a section; {@link #KEPT} is "Kept files"; an unknown technique is its own text. */
    public static String title(String key) {
        if (KEPT.equals(key)) return "Kept files";
        String[] w = WORDS.get(key);
        return w != null ? w[0] : key;
    }

    /** One line saying what the section is: the table above, else the first sentence of the technique's explanation. */
    public static String blurb(String key) {
        if (KEPT.equals(key)) return "These stay as they are. Pick any to delete or compress instead.";
        String[] w = WORDS.get(key);
        if (w != null && w[1] != null) return w[1];
        String what = Techniques.info(key).what;
        if (what == null || what.isEmpty()) return "";
        int i = what.indexOf(". ");
        return i > 0 ? what.substring(0, i + 1) : what;
    }

    /** Heading of a band on the sections screen. */
    public static String bandTitle(String band) {
        switch (band) {
            case SAFE: return "Safe to remove";
            case LOOK: return "Worth a look";
            case SMALLER: return "Make smaller";
            default: return "Your own picks";
        }
    }

    /** Heading of a group of kept files (FinalPlan.group(e, KEEP)) inside "Kept files". */
    public static String keepGroupTitle(String group) {
        if ("You chose to keep".equals(group)) return "You chose to keep these";
        if (FinalPlan.LEARNED_KEEP.equals(group)) return "Kept from your habits";
        if (FinalPlan.MODEL_KEEP.equals(group)) return "Kept by the trained model";
        if ("Nothing to do".equals(group)) return "Nothing suggested";
        return group;
    }

    /** What one file of this type is called ("photo", "video"...). */
    public static String noun(String type) {
        if (Tags.IMAGE.equals(type)) return "photo";
        if (Tags.VIDEO.equals(type)) return "video";
        if (Tags.AUDIO.equals(type)) return "track";
        return "file";
    }
}
