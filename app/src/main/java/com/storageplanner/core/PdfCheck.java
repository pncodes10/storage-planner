package com.storageplanner.core;

import java.util.List;
import java.util.Locale;

/**
 * What a PDF is, from its name and the text on its first page: a ticket or boarding pass, a payment receipt, a bill or
 * invoice, a one-time code, an important paper (ID, certificate, policy, agreement, medical report, statement, warranty...)
 * or just a document. The kind goes into FileItem.category (and the date read on it into catDate), so the rules can give
 * each kind a time limit (BuiltInRules: pdf_*), and an important paper is never suggested for removal.
 *
 * Page 1 is drawn as a picture (Platform.pdfPage) and read with the same text reader as photos. When it gives few words it
 * is read again in greyscale (coloured boxes, as on ID cards, can defeat the reader), and when it is still nearly empty
 * (a cover page) page 2 is read too. A PDF that cannot be opened (password, damage) or whose text cannot be made out
 * (another script) is UNREAD: never removed, unless its name says what it is. Text is never kept for an important paper.
 *
 * Tested on 60 invented PDFs (tools/pdf_corpus, PdfCorpusTest) and in PdfCheckTest.
 */
public final class PdfCheck {
    private PdfCheck() {}

    /** Bumped when the way PDFs are judged changes, so they are looked at again. 2: greyscale, page 2, unread, warranty, names. */
    public static final int VERSION = 6;        // 3: ID words on bookings and receipts, hotel bookings; 4: reading material, pages, scans; 5: picture-heavy PDFs, page 2 under 40 words, magazines; 6: unreadable back at 15 clear words
    /** Long edge of a drawn page (enough for the text reader to read body text). */
    public static final int EDGE = 1600;
    /** Category of an important paper (never removed); a PDF only. */
    public static final String IMPORTANT = "important";
    /** Category of a PDF that could not be opened or read: never removed (a PDF only). */
    public static final String UNREAD = "unread";
    /** Category of reading material: an e-book, manual, brochure, catalogue, magazine or course material (can be had again). */
    public static final String READING = "reading";
    /** A PDF this big or bigger is "large" (Settings, PDFs): shrunk when it is a scan, removed by content when old. */
    public static volatile long largeBytes = 10_000_000L;
    /** PDFs smaller than this are not drawn or read (Settings, PDFs): their name alone decides. */
    public static final long SMALL_DEFAULT = 100L << 10;
    /** Below this many clear words page 1 is read again in greyscale; below PAGE2_WORDS page 2 is read too (a cover, a title page). */
    static final int FEW_WORDS = 8, PAGE2_WORDS = 40;
    /** Text is "unreadable" (another script, a poor scan) when it has many marks but fewer clear words than this. Separate
     *  from PAGE2_WORDS: 2.7.0 shared the two, and designed pages with stylised text (20 clear words of 120) became unread. */
    static final int UNREAD_WORDS = 15;

    public static boolean worthy(FileItem f) { return "pdf".equals(f.type); }

    // ---- words in a file name (lower case, separators as spaces, joined words split: AccountStatement_Nov2026 -> account statement nov 2026)
    /** Always important, whatever the page says. */
    static final String[] N_IMPORTANT = {"aadhaar", "aadhar", "pan card", "pancard", "passport", "licence", "license", "voter", "certificate",
            "marksheet", "mark sheet", "transcript", "degree", "diploma", "agreement", "contract", "deed", "lease",
            "rent agreement", "medical", "prescription", "discharge", "salary", "payslip", "pay slip", "salary slip", "salaryslip",
            "form 16", "form16", "itr", "tax return", "resume", "offer letter", "relieving", "experience letter",
            "marriage", "warranty", "guarantee", "id card", "kyc", "bank statement", "account statement", "stmt", "estmt", "e stmt",
            "estatement", "e statement", "insurance policy", "accountstatement", "bankstatement"};
    /** Important unless the page clearly reads as a ticket, payment or one-time code ("cancellation policy", "trip report"). */
    static final String[] N_IMPORTANT_WEAK = {"policy", "insurance", "will", "report", "lab", "statement", "cv", "appointment", "birth",
            "property", "registration", "rc"};
    static final String[] N_TICKET = {"ticket", "eticket", "e ticket", "boarding", "boarding pass", "boardingpass", "pnr", "irctc", "itinerary",
            "booking", "bookmyshow", "e pass"};
    static final String[] N_PAYMENT = {"receipt", "payment", "txn", "transaction", "upi", "paid"};
    static final String[] N_BILL = {"invoice", "bill", "order"};
    static final String[] N_OTP = {"otp"};

    // ---- words on the page that make a paper important (on top of TextRules' ID words)
    static final String[] T_IMPORTANT = {"certificate", "certify that", "this is to certify", "marksheet", "statement of marks", "grade card",
            "university", "board of", "agreement", "hereinafter",
            "witnesseth", "whereas", "deed", "lessor", "lessee", "landlord", "tenant", "patient", "diagnosis", "prescription", "rx",
            "hospital", "laboratory", "report date", "account statement", "statement of account", "opening balance", "closing balance",
            "salary slip", "pay slip", "payslip", "net pay", "form 16", "income tax return", "acknowledgement number", "assessment year",
            "offer letter", "appointment letter", "date of joining", "registration certificate", "chassis"};
    /** Insurance words: important on a policy, but a train ticket lists travel insurance too, so they do not count on a ticket. */
    static final String[] T_INSURANCE = {"policy number", "policy no", "sum assured", "sum insured", "insured", "premium"};
    /** Words of reading material (books, manuals, brochures, catalogues, magazines, course material). */
    static final String[] T_READING = {"table of contents", "contents", "chapter", "isbn", "edition", "all rights reserved", "copyright",
            "user manual", "owner's manual", "instruction manual", "instructions for use", "user guide", "quick start guide", "safety instructions",
            "brochure", "catalogue", "catalog", "price list", "magazine", "newsletter", "volume", "published by", "publisher", "foreword", "preface",
            "appendix", "bibliography", "references", "syllabus", "lecture", "module", "course", "exercise", "exercises", "glossary",
            // magazines and newsletters
            "issue", "this issue", "inside this issue", "cover story", "editorial", "editor", "subscribe", "subscription", "monthly",
            "weekly", "special edition", "advertisement", "advertorial", "vol", "e-paper", "epaper", "newspaper"};
    /** Names of reading material (only when the page itself says nothing specific). */
    static final String[] N_READING = {"magazine", "brochure", "catalogue", "catalog", "manual", "ebook", "e book", "book", "newsletter",
            "guide", "handbook", "epaper", "e paper", "newspaper", "issue", "edition", "notes", "syllabus", "lookbook", "menu"};
    /** One of these alone makes a paper important (a warranty card reads like an invoice). */
    static final String[] T_WARRANTY = {"warranty", "guarantee card", "guarantee certificate", "warranty card", "warranty certificate"};

    /** The name as words: lower case, joined words and numbers split, separators as spaces, padded with spaces. */
    static String words(String name) {
        String n = name.replaceAll("(?i)\\.pdf$", "")
                .replaceAll("([a-z])([A-Z])", "$1 $2").replaceAll("([A-Z]+)([A-Z][a-z])", "$1 $2")
                .replaceAll("([A-Za-z])([0-9])", "$1 $2").replaceAll("([0-9])([A-Za-z])", "$1 $2");
        return " " + n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim() + " ";
    }

    /** What a PDF is from its file name alone: a PhotoCategory id, IMPORTANT, or null when the name says nothing. */
    public static String fromName(String name) {
        String n = words(name), joined = " " + n.replace(" ", "") + " ";
        if (any(n, N_IMPORTANT) || any(joined, N_IMPORTANT) || any(n, N_IMPORTANT_WEAK)) return IMPORTANT;
        if (any(n, N_OTP)) return PhotoCategory.OTP;
        if (any(n, N_TICKET)) return PhotoCategory.TICKET;
        if (any(n, N_PAYMENT)) return PhotoCategory.PAYMENT;
        if (any(n, N_BILL)) return PhotoCategory.BILL;
        if (any(n, N_READING)) return READING;
        return null;
    }

    /** Whether the name's importance is only from a weak word (policy, report, statement...). */
    static boolean weakName(String name) {
        String n = words(name), joined = " " + n.replace(" ", "") + " ";
        return !any(n, N_IMPORTANT) && !any(joined, N_IMPORTANT) && any(n, N_IMPORTANT_WEAK);
    }

    /** A word or phrase of keys appears as whole words in n (" word word "). */
    private static boolean any(String n, String[] keys) {
        for (String k : keys) if (n.contains(" " + k + " ")) return true;
        return false;
    }

    /** What a PDF is: from the text read (words may be null when it was not read) and its name. */
    public static TextRules.Verdict judge(String name, TextRules.Words words, double aspect, long now) {
        TextRules.Verdict v = new TextRules.Verdict();
        String byName = fromName(name);
        boolean shortLived = false;
        if (words != null) {
            v = TextRules.classify(words, aspect, false, false, now);
            String t = TextRules.clean(words);
            if (PhotoCategory.ID.equals(v.kind)) return v;
            boolean ticket = PhotoCategory.TICKET.equals(v.kind);
            shortLived = ticket || PhotoCategory.PAYMENT.equals(v.kind) || PhotoCategory.OTP.equals(v.kind);
            StringBuilder why = new StringBuilder();
            int imp = TextRules.hits(t, T_IMPORTANT, why);
            if (!ticket) imp += TextRules.hits(t, T_INSURANCE, why);       // a ticket's travel insurance does not make it a policy
            int warranty = shortLived ? 0 : TextRules.hits(t, T_WARRANTY, why);
            // important whatever else it looks like (a policy schedule or statement lists amounts and dates like a bill); a
            // "one-time code" page with any important word is a report or letter that happens to say "valid for"
            if (warranty >= 1 || imp >= 3 || imp >= 2 && !shortLived || imp >= 1 && (PhotoCategory.DOCUMENT.equals(v.kind) || v.kind == null
                    || PhotoCategory.OTP.equals(v.kind))) {
                v.kind = IMPORTANT; v.why = why.toString(); v.date = 0;
                return v;
            }
        }
        // the name: an important name wins, except a weak word (policy, report...) against a page that clearly reads as short-lived
        if (IMPORTANT.equals(byName) && !(shortLived && weakName(name))) { v.kind = IMPORTANT; v.why = "the file name"; v.date = 0; return v; }
        String nameKind = IMPORTANT.equals(byName) ? null : byName;
        if (nameKind != null && (v.kind == null || PhotoCategory.DOCUMENT.equals(v.kind))) {
            v.kind = nameKind;
            v.why = (v.why.length() == 0 ? "" : v.why + "; ") + "the file name";
        }
        if (v.kind == null) v.kind = PhotoCategory.DOCUMENT;
        // a plain document that reads like a book, manual, brochure or course material (two of their words)
        if (PhotoCategory.DOCUMENT.equals(v.kind) && words != null) {
            StringBuilder why = new StringBuilder();
            if (TextRules.hits(TextRules.clean(words), T_READING, why) >= 2) { v.kind = READING; v.why = why.toString(); v.date = 0; }
        }
        return v;
    }

    // ------------------------------------------------------------------ reading a PDF
    /** Read page 1 again in greyscale: it gave few clear words. */
    public static boolean needsGrey(TextRules.Words p1) { return p1 != null && TextRules.goodWords(p1) < FEW_WORDS; }

    /** Read page 2 too: what was read of page 1 is nearly empty (a cover page). */
    public static boolean needsPage2(TextRules.Words best) { return best != null && TextRules.goodWords(best) < PAGE2_WORDS; }

    /** The words to judge: page 1, or its greyscale reading when that is clearer, plus page 2 when page 1 is nearly empty. */
    public static TextRules.Words chosen(TextRules.Words p1, TextRules.Words grey, TextRules.Words p2) {
        TextRules.Words w = p1;
        if (needsGrey(p1) && grey != null && TextRules.goodWords(grey) > TextRules.goodWords(p1)) w = grey;
        if (needsPage2(w) && p2 != null && TextRules.goodWords(p2) > 0) {
            TextRules.Words m = new TextRules.Words();
            for (int i = 0; i < w.text.size(); i++) m.add(w.text.get(i), w.conf.get(i));
            for (int i = 0; i < p2.text.size(); i++) m.add(p2.text.get(i), p2.conf.get(i));
            w = m;
        }
        return w;
    }

    /**
     * What a PDF is, from what could be read of it. drawn: page 1 could be drawn (false: password, damage, no pages);
     * p1: page 1's words (null when there is no reader); grey and p2 as read by read() (null when not needed or not there).
     * A PDF that could not be opened, or whose text is mostly unreadable (another script), is UNREAD unless its name says
     * what it is.
     */
    public static TextRules.Verdict judgeRead(String name, boolean drawn, TextRules.Words p1, TextRules.Words grey, TextRules.Words p2,
                                              double aspect, long now) {
        if (!drawn) {
            TextRules.Verdict v = judge(name, null, aspect, now);
            if (fromName(name) == null) { v.kind = UNREAD; v.why = "it could not be opened (password-protected or damaged)"; }
            return v;
        }
        TextRules.Words w = chosen(p1, grey, p2);
        TextRules.Verdict v = judge(name, w, aspect, now);
        if (w != null && PhotoCategory.DOCUMENT.equals(v.kind) && fromName(name) == null && unreadable(w)) {
            v.kind = UNREAD; v.why = "its text could not be made out (another script, or a poor scan)";
        }
        return v;
    }

    /** Many marks were found but few of them are clear words: text the reader cannot make out. */
    static boolean unreadable(TextRules.Words w) {
        int all = w.text.size(), good = TextRules.goodWords(w);
        return all >= 25 && good < UNREAD_WORDS && good < 0.4 * all;
    }

    /** What was read of a PDF (read()). */
    public static final class Read {
        public boolean drawn;            // page 1 could be drawn
        public int pages;                // its page count (0 = unknown)
        public int[] page1;              // page 1's pixels (ARGB), dims below; null when not drawn
        public int width, height, w, h;  // page 1 in points, and as drawn
        public TextRules.Words p1, grey, p2;
        public long drawMs, readMs;
        public double aspect() { return w > 0 && h > 0 ? w / (double) h : 0.71; }
        public TextRules.Words chosen() { return PdfCheck.chosen(p1, grey, p2); }
    }

    /** Draws page 1 and reads it; reads it again in greyscale, and reads page 2, when needed (see chosen()). */
    public static Read read(Platform pf, String path) {
        Read r = new Read();
        try {
            int[] dims = new int[5];
            long t0 = System.nanoTime();
            int[] px = pf.pdfPage(path, 0, EDGE, dims);
            r.drawMs = (System.nanoTime() - t0) / 1000000;
            if (px == null || dims[2] <= 0 || dims[3] <= 0) return r;
            r.drawn = true; r.page1 = px; r.pages = dims[4];
            r.width = dims[0]; r.height = dims[1]; r.w = dims[2]; r.h = dims[3];
            t0 = System.nanoTime();
            r.p1 = pf.readText(path, px, r.w, r.h);
            if (r.p1 != null && needsGrey(r.p1)) r.grey = pf.readText(path, grey(px), r.w, r.h);
            if (r.p1 != null && r.pages > 1 && needsPage2(chosen(r.p1, r.grey, null))) {
                int[] d2 = new int[5];
                int[] q = pf.pdfPage(path, 1, EDGE, d2);
                if (q != null && d2[2] > 0 && d2[3] > 0) r.p2 = pf.readText(path, q, d2[2], d2[3]);
            }
            r.readMs = (System.nanoTime() - t0) / 1000000;
        } catch (Throwable ignored) {}
        return r;
    }

    /** The picture in greyscale (same size, ARGB). */
    public static int[] grey(int[] px) {
        int[] g = new int[px.length];
        for (int i = 0; i < px.length; i++) {
            int c = px[i], y = (299 * ((c >> 16) & 255) + 587 * ((c >> 8) & 255) + 114 * (c & 255)) / 1000;
            g[i] = 0xFF000000 | y << 16 | y << 8 | y;
        }
        return g;
    }

    /** A PDF smaller than this is never shrunk, so it is not checked for being a scan. */
    static final long SCAN_MIN = 1L << 20;

    /** A PDF below the size limit in Settings: not drawn or read, its name alone decides (no suggestion it would not get anyway). */
    public static void nameOnly(FileItem f, long now) {
        apply(f, judge(f.name(), null, 0.71, now), null);
        f.pdfScan = 0;
    }

    /** look(): the page was read; it was drawn but the text reader gave nothing (no reader); it could not be drawn or read was off. */
    public static final int READ = 1, NO_READER = 0, NOT_READ = -1;

    /**
     * Looks at a PDF (read(), then judgeRead()) and sets category, catDate and text. Without a reader, or with reading off,
     * the name alone decides and the PDF is looked at again next time (pdfVersion stays 0).
     */
    public static int look(Platform pf, FileItem f, long now, boolean read) {
        if (!read) {
            apply(f, judge(f.name(), null, 0.71, now), null);
            f.pdfVersion = 0; f.textPending = true;
            return NOT_READ;
        }
        Read r = read(pf, f.abs);
        if (r.drawn) { f.width = r.width; f.height = r.height; f.pdfPages = Math.max(0, r.pages); }
        f.pdfScan = f.size >= SCAN_MIN ? PdfScan.read(new java.io.File(f.abs)).kind() : 0;
        if (r.drawn && r.p1 == null) {                      // drawn, but no text reader here: the name decides for now
            apply(f, judge(f.name(), null, r.aspect(), now), null);
            f.pdfVersion = 0; f.textPending = true;
            return NO_READER;
        }
        TextRules.Words w = r.drawn ? r.chosen() : null;
        apply(f, judgeRead(f.name(), r.drawn, r.p1, r.grey, r.p2, r.aspect(), now), w);
        return r.drawn ? READ : NOT_READ;
    }

    static void apply(FileItem f, TextRules.Verdict v, TextRules.Words w) {
        f.category = v.kind;
        f.catDate = v.date;
        boolean keepText = w != null && !IMPORTANT.equals(v.kind) && !PhotoCategory.ID.equals(v.kind) && !UNREAD.equals(v.kind);   // (reading material's text is kept)
        String t = keepText ? TextRules.clean(w) : null;
        f.text = t == null || t.isEmpty() ? null : t.length() > 400 ? t.substring(0, 400) : t;
        f.textPending = false;
        f.pdfVersion = VERSION;
    }

    /** Takes over what was found last time (unchanged file, same version). */
    public static void copy(FileItem from, FileItem to) {
        to.category = from.category; to.catDate = from.catDate; to.text = from.text; to.textPending = false;
        to.width = from.width; to.height = from.height; to.pdfVersion = from.pdfVersion; to.pdfPages = from.pdfPages; to.pdfScan = from.pdfScan;
    }

    // ------------------------------------------------------------------ Algorithm Lab
    /** What the plan does with one judged PDF, as the analysis would (these rules, this date): the action, the rule's reason, the pile. */
    public static final class Decision {
        public String action;          // FinalPlan.DELETE / COMPRESS / KEEP
        public String technique;       // the rule's group (Techniques), or null when nothing applies
        public String why;             // the rule's own reason ("Ticket for 12 Mar 2026, which has passed"), or ""
        public String pile;            // the Clean up pile's title, or null
        public boolean protectedPaper; // kept because it reads like an important paper
    }

    public static Decision decide(FileItem f, RuleSet rules, long now) {
        Scanner.Result r = new Scanner.Result();
        r.now = now;
        r.files.add(f);
        UnitBuilder ub = new UnitBuilder(r, new Estimates(), 34, rules);
        java.util.Map<String, Unit> units = new java.util.HashMap<String, Unit>();
        for (Unit u : ub.units) units.put(u.id, u);
        List<FinalPlan.Entry> l = FinalPlan.build(r.files, units, new java.util.HashMap<String, String>(), new java.util.HashSet<String>(),
                new java.util.HashMap<String, String>());
        Decision d = new Decision();
        d.action = FinalPlan.KEEP; d.why = "";
        for (FinalPlan.Entry e : l) {
            if (e.file != f) continue;
            d.action = e.action;
            d.technique = e.option != null ? e.option.technique : e.reason().isEmpty() ? null : e.reason();
            d.why = e.option != null && e.option.why != null ? e.option.why : "";
            String p = Piles.of(e);
            d.pile = p == null ? null : Piles.title(p);
            d.protectedPaper = Techniques.PDF_IMPORTANT.equals(e.reason());
        }
        if (!d.protectedPaper && FinalPlan.KEEP.equals(d.action) && (IMPORTANT.equals(f.category) || PhotoCategory.ID.equals(f.category) || UNREAD.equals(f.category)))
            d.protectedPaper = true;
        return d;
    }
}
