package com.storageplanner.core;

import java.util.List;
import java.util.Locale;

/**
 * What a PDF is, from its name and the text on its first page: a ticket or boarding pass, a payment receipt, a bill or
 * invoice, a one-time code, an important paper (ID, certificate, policy, agreement, medical report, statement...) or
 * just a document. The kind goes into FileItem.category (and the date read on it into catDate), so the rules can give
 * each kind a time limit (BuiltInRules: pdf_*), and an important paper is never suggested for removal.
 *
 * Page 1 is drawn as a picture (Platform.pdfPage) and read with the same text reader as photos; without a reader, or
 * for a PDF that cannot be drawn, the name alone decides. Text is never kept for an important paper.
 */
public final class PdfCheck {
    private PdfCheck() {}

    /** Bumped when the way PDFs are judged changes, so they are looked at again. */
    public static final int VERSION = 1;
    /** Long edge of the drawn first page (enough for the text reader to read body text). */
    public static final int EDGE = 1600;
    /** Category of an important paper (never removed); a PDF only. */
    public static final String IMPORTANT = "important";

    public static boolean worthy(FileItem f) { return "pdf".equals(f.type); }

    // ---- words in a file name (lower case, separators as spaces)
    static final String[] N_IMPORTANT = {"aadhaar", "aadhar", "pan card", "pancard", "passport", "licence", "license", "voter", "certificate",
            "marksheet", "mark sheet", "transcript", "degree", "diploma", "policy", "insurance", "agreement", "contract", "deed", "lease",
            "rent agreement", "will", "medical", "report", "prescription", "lab", "discharge", "statement", "salary", "payslip", "pay slip",
            "form 16", "form16", "itr", "tax return", "resume", "cv", "offer letter", "appointment", "relieving", "experience letter",
            "birth", "marriage", "property", "registration", "rc", "warranty", "id card", "kyc"};
    static final String[] N_TICKET = {"ticket", "eticket", "e ticket", "boarding", "boarding pass", "boardingpass", "pnr", "irctc", "itinerary",
            "booking", "bookmyshow", "e pass"};
    static final String[] N_PAYMENT = {"receipt", "payment", "txn", "transaction", "upi", "paid"};
    static final String[] N_BILL = {"invoice", "bill", "order"};
    static final String[] N_OTP = {"otp"};

    // ---- words on the page that make a paper important (on top of TextRules' ID words)
    static final String[] T_IMPORTANT = {"certificate", "certify that", "this is to certify", "marksheet", "statement of marks", "grade card",
            "university", "board of", "policy number", "policy no", "sum assured", "insured", "premium", "agreement", "hereinafter",
            "witnesseth", "whereas", "deed", "lessor", "lessee", "landlord", "tenant", "patient", "diagnosis", "prescription", "rx",
            "hospital", "laboratory", "report date", "account statement", "statement of account", "opening balance", "closing balance",
            "salary slip", "pay slip", "payslip", "net pay", "form 16", "income tax return", "acknowledgement number", "assessment year",
            "offer letter", "appointment letter", "date of joining", "warranty", "registration certificate", "chassis"};

    /** What a PDF is from its file name alone: a PhotoCategory id, IMPORTANT, or null when the name says nothing. */
    public static String fromName(String name) {
        String n = " " + name.toLowerCase(Locale.ROOT).replaceAll("\\.pdf$", "").replaceAll("[^a-z0-9]+", " ").trim() + " ";
        if (any(n, N_IMPORTANT)) return IMPORTANT;
        if (any(n, N_OTP)) return PhotoCategory.OTP;
        if (any(n, N_TICKET)) return PhotoCategory.TICKET;
        if (any(n, N_PAYMENT)) return PhotoCategory.PAYMENT;
        if (any(n, N_BILL)) return PhotoCategory.BILL;
        return null;
    }

    /** A word or phrase of keys appears as whole words in n (" word word "). */
    private static boolean any(String n, String[] keys) {
        for (String k : keys) if (n.contains(" " + k + " ")) return true;
        return false;
    }

    /** What a PDF is: from the text on page 1 (words may be null when it was not read) and its name. */
    public static TextRules.Verdict judge(String name, TextRules.Words words, double aspect, long now) {
        TextRules.Verdict v = new TextRules.Verdict();
        String byName = fromName(name);
        if (words != null) {
            v = TextRules.classify(words, aspect, false, false, now);
            String t = TextRules.clean(words);
            StringBuilder why = new StringBuilder();
            int imp = TextRules.hits(t, T_IMPORTANT, why);
            // an ID, or a page that reads like a certificate, policy, agreement, report or statement, is important,
            // whatever else it looks like (a policy schedule lists amounts and dates like a bill)
            if (PhotoCategory.ID.equals(v.kind)) return v;
            boolean shortLived = PhotoCategory.TICKET.equals(v.kind) || PhotoCategory.PAYMENT.equals(v.kind) || PhotoCategory.OTP.equals(v.kind);
            if (imp >= 3 || imp >= 2 && !shortLived || imp >= 1 && (PhotoCategory.DOCUMENT.equals(v.kind) || v.kind == null)) {
                v.kind = IMPORTANT; v.why = why.toString(); v.date = 0;
                return v;
            }
        }
        // the name: an important name always wins; otherwise it decides only when the text said nothing specific
        if (IMPORTANT.equals(byName)) { v.kind = IMPORTANT; v.why = "the file name"; v.date = 0; return v; }
        if (byName != null && (v.kind == null || PhotoCategory.DOCUMENT.equals(v.kind))) {
            v.kind = byName;
            v.why = (v.why.length() == 0 ? "" : v.why + "; ") + "the file name";
        }
        if (v.kind == null) v.kind = PhotoCategory.DOCUMENT;
        return v;
    }

    /** look(): page 1 was read; it was drawn but the text reader gave nothing (no reader); it could not be drawn or read was off. */
    public static final int READ = 1, NO_READER = 0, NOT_READ = -1;

    /**
     * Looks at a PDF: draws page 1, reads it (when read is true), and sets category, catDate and text; the name decides
     * when there is no text. A PDF whose text could not be read for want of a reader is looked at again next time
     * (pdfVersion stays 0); one that cannot be drawn is not.
     */
    public static int look(Platform pf, FileItem f, long now, boolean read) {
        TextRules.Words w = null;
        double aspect = 0.71;
        int out = NOT_READ;
        boolean drawn = false;
        if (read) {
            try {
                int[] dims = new int[4];
                int[] px = pf.pdfPage(f.abs, EDGE, dims);
                if (px != null && dims[2] > 0 && dims[3] > 0) {
                    drawn = true;
                    f.width = dims[0]; f.height = dims[1];
                    aspect = dims[2] / (double) dims[3];
                    w = pf.readText(f.abs, px, dims[2], dims[3]);
                    out = w != null ? READ : NO_READER;
                }
            } catch (Throwable ignored) {}
        }
        apply(f, judge(f.name(), w, aspect, now), w);
        if (!read || drawn && w == null) { f.pdfVersion = 0; f.textPending = true; }
        return out;
    }

    static void apply(FileItem f, TextRules.Verdict v, TextRules.Words w) {
        f.category = v.kind;
        f.catDate = v.date;
        boolean keepText = w != null && !IMPORTANT.equals(v.kind) && !PhotoCategory.ID.equals(v.kind);
        String t = keepText ? TextRules.clean(w) : null;
        f.text = t == null || t.isEmpty() ? null : t.length() > 400 ? t.substring(0, 400) : t;
        f.textPending = false;
        f.pdfVersion = VERSION;
    }

    /** Takes over what was found last time (unchanged file, same version). */
    public static void copy(FileItem from, FileItem to) {
        to.category = from.category; to.catDate = from.catDate; to.text = from.text; to.textPending = false;
        to.width = from.width; to.height = from.height; to.pdfVersion = from.pdfVersion;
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
        if (!d.protectedPaper && FinalPlan.KEEP.equals(d.action) && (IMPORTANT.equals(f.category) || PhotoCategory.ID.equals(f.category)))
            d.protectedPaper = true;
        return d;
    }
}
