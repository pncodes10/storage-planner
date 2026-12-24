package com.storageplanner.core;

import java.util.Locale;

/**
 * Sorting pictures into categories for browsing and for deletion suggestions. Uses, in this order:
 * file details (screenshot? chat app? download?), codes found in the picture, the text in it (when read),
 * and picture measurements (text rows, paper, flat screen areas, darkness, blur, faces).
 */
public final class PhotoCategory {
    private PhotoCategory() {}

    public static final String QR = "qr", RECEIPT = "receipt", BILL = "bill", DOCUMENT = "document", PAYMENT = "payment", OTP = "otp",
            TICKET = "ticket", CHAT = "chat", GREETING = "greeting", ID = "id", SCREENSHOT = "screenshot", ACCIDENTAL = "accidental",
            PEOPLE = "people", PHOTO = "photo", GRAPHIC = "graphic";

    /** Every category, in the order shown when browsing. */
    public static final String[] ALL = {PEOPLE, PHOTO, SCREENSHOT, CHAT, PAYMENT, OTP, TICKET, RECEIPT, BILL, DOCUMENT, QR, GREETING, ACCIDENTAL, GRAPHIC, ID};

    public static String label(String c) {
        if (c == null) return "Not sorted yet";
        switch (c) {
            case QR: return "QR codes & barcodes";
            case RECEIPT: return "Receipts";
            case BILL: return "Bills & invoices";
            case DOCUMENT: return "Documents & text";
            case PAYMENT: return "Payment screenshots";
            case OTP: return "One-time codes";
            case TICKET: return "Tickets & passes";
            case CHAT: return "Chat screenshots";
            case GREETING: return "Greetings & forwards";
            case ID: return "ID documents (sensitive)";
            case PdfCheck.IMPORTANT: return "Important papers";
            case PdfCheck.UNREAD: return "PDFs that could not be read";
            case PdfCheck.READING: return "Books, manuals and brochures";
            case SCREENSHOT: return "Other screenshots";
            case ACCIDENTAL: return "Accidental shots";
            case PEOPLE: return "People";
            case PHOTO: return "Photos without faces";
            case GRAPHIC: return "Graphics & images";
            default: return c;
        }
    }

    public static String describe(String c) {
        if (c == null) return "";
        switch (c) {
            case QR: return "Pictures of QR codes and barcodes; the code is read, so you can see what it was for.";
            case RECEIPT: return "Shop and restaurant receipts.";
            case BILL: return "Invoices and bills (utility, phone, online orders).";
            case DOCUMENT: return "Pages, notes and other pictures that are mostly text.";
            case PAYMENT: return "UPI and bank payment confirmations. Your bank statement keeps these too.";
            case OTP: return "Screenshots of one-time passwords and login codes; useless after a few minutes.";
            case TICKET: return "Train, flight, bus and movie tickets and boarding passes.";
            case CHAT: return "Screenshots of chat conversations.";
            case GREETING: return "Good-morning, festival and other greeting images, mostly forwarded in chats.";
            case PdfCheck.READING: return "E-books, manuals, brochures, catalogues, magazines and course material (PDF). Most can be downloaded again.";
            case PdfCheck.UNREAD: return "PDFs that could not be opened (password, damage) or whose text could not be made out. Never suggested for deletion.";
            case PdfCheck.IMPORTANT: return "Certificates, mark sheets, policies, agreements, medical reports, statements and pay slips (PDF). Never suggested for deletion.";
            case ID: return "Aadhaar, PAN, passport, licence and similar. Never suggested for deletion; keep them somewhere safe.";
            case SCREENSHOT: return "Screenshots that are none of the above.";
            case ACCIDENTAL: return "Very dark, covered or badly shaken shots.";
            case PEOPLE: return "Photos with faces.";
            case PHOTO: return "Places, things, food, pets, nature: photos with no faces and no text.";
            case GRAPHIC: return "Images that are not camera photos: stickers, wallpapers, designs.";
            default: return "";
        }
    }

    /** What sorting found for one picture. */
    public static final class Result {
        public String category;
        public String code;            // text of a QR code or barcode, if any
        public long date;              // date found in the text (tickets, receipts), 0 if none
        public String why = "";
    }

    /**
     * Picks the category. area: storage area from the Classifier; sig: picture measurements; code: decoded
     * QR/barcode text or null; text: the reader's verdict or null when the text was not read; faces: faces found
     * (-1 = not checked).
     */
    public static Result classify(FileItem f, ImageSignals.S sig, String code, TextRules.Verdict text, int faces) {
        Result r = new Result();
        r.code = code;
        boolean shot = isScreenshot(f);
        if (text != null && sig != null && !ID.equals(text.kind) && onlyForId(f, sig)) text = null;   // a person holding a poster stays a person
        if (text != null && text.kind != null) {
            r.category = text.kind; r.date = text.date;
            r.why = text.why.isEmpty() ? "" : "Text: " + text.why;
            boolean twoD = code != null && !code.startsWith("Barcode");      // 1-D "barcodes" are easily seen in lines of text
            if (twoD && (text.kind.equals(DOCUMENT) || text.kind.equals(GREETING))) { r.category = QR; r.why = "Contains a code"; }
            if (shot && text.kind.equals(DOCUMENT)) { r.category = SCREENSHOT; r.why = ""; }
            return r;
        }
        if (code != null) { r.category = QR; r.why = "Contains a code"; return r; }
        if (sig == null) { r.category = shot ? SCREENSHOT : PHOTO; return r; }
        if (shot) { r.category = SCREENSHOT; return r; }
        if (accidental(sig)) { r.category = ACCIDENTAL; r.why = sig.darkFrac > 0.6 ? "Almost completely dark" : "Very blurred, no detail"; return r; }
        if (text != null && text.goodWords >= 25) { r.category = DOCUMENT; r.why = text.goodWords + " words"; return r; }
        if (sig.flat >= 0.35 && !isCamera(f) && !sig.wordy() && (text == null || text.goodWords < 5)) { r.category = GRAPHIC; return r; }
        if (sig.flat >= 0.35 && !isCamera(f)) { r.category = DOCUMENT; r.why = "Mostly text"; return r; }
        if (sig.wordy() && sig.paper >= 0.3 && sig.flat >= 0.12) { r.category = DOCUMENT; r.why = "Looks like a page of text"; return r; }
        // a photo of a page of paper (handwritten notes, printed sheets), even where the text cannot be read; a face
        // means someone is holding it up, which is a photo of a person. Only ever moves a picture INTO Documents.
        if (sig.page() && faces <= 0) { r.category = DOCUMENT; r.why = "Looks like a handwritten or printed page"; return r; }
        r.category = faces > 0 ? PEOPLE : PHOTO;
        return r;
    }

    /** Names Mirage gives a real person. "person" alone is not enough: it says that for hands and for people far in the background too. */
    private static final java.util.regex.Pattern NAMED_PERSON = java.util.regex.Pattern.compile(
            "\\b(man|woman|people|boy|girl|child|baby|kid|lady|men|women|bride|groom)\\b");

    /** Whether Mirage named a man, woman, child... among the things it saw (FileItem.mirageObjects). */
    public static boolean namesPerson(String mirageObjects) {
        return mirageObjects != null && NAMED_PERSON.matcher(mirageObjects.replace('_', ' ').toLowerCase(Locale.ROOT)).find();
    }

    /**
     * Settles the picture's one category and its date (FileItem.category, catDate) from the two answers it may have:
     * Mirage's (v3Category), and until Mirage has looked the app's own (v2Category). A photo Mirage calls People stays one
     * only when a face was found or Mirage names a man, woman or child; a photo with a face is a photo of People. "A code"
     * only says that Mirage read nothing more in it, so a bill, receipt, payment, ticket or page the app's own reader found
     * around the code stays that. Files without an answer of the app's own sorting (PDFs, files never sorted) are left as they are. Nothing about protection
     * is decided here: people Mirage counted (miragePeople) stay protected whatever the category says.
     */
    public static void settle(FileItem f) {
        if (f.v2Category == null) return;
        boolean looked = f.mirageVersion > 0 && f.v3Category != null;
        String c = looked ? f.v3Category : f.v2Category;
        if (looked && PEOPLE.equals(c) && f.faces <= 0 && !namesPerson(f.mirageObjects)) c = PHOTO;
        else if (looked && PHOTO.equals(c) && f.faces > 0) c = PEOPLE;
        else if (looked && QR.equals(c) && paper(f.v2Category)) c = f.v2Category;
        f.category = c;
        f.catDate = !looked ? f.v2Date : f.v3Date > 0 ? f.v3Date : c.equals(f.v2Category) ? f.v2Date : 0;
        if (idDocument(f)) f.text = null;                                  // the words of an ID document are never kept
    }

    /** A kind of paper that often has a code on it. */
    static boolean paper(String c) { return RECEIPT.equals(c) || BILL.equals(c) || PAYMENT.equals(c) || TICKET.equals(c) || DOCUMENT.equals(c); }

    /** The app's own answer for a picture (what settle starts from), also for one that has not been settled. */
    static String own(FileItem f) { return f.v2Category != null ? f.v2Category : f.category; }
    static long ownDate(FileItem f) { return f.v2Category != null ? f.v2Date : f.catDate; }

    /** An ID document: when either answer says so. Protection must not hang on which of the two is asked. */
    public static boolean idDocument(FileItem f) { return ID.equals(f.category) || ID.equals(f.v2Category); }

    /** Shaken: focus below SHAKEN and the sharpest parts below SHAKEN_PEAK (PhotoQuality.focus). */
    public static final double SHAKEN = 0.12, SHAKEN_PEAK = 0.3;

    /** Dark (lens covered, pocket), almost featureless, or so shaken that nothing is sharp anywhere; never with text. */
    public static boolean accidental(ImageSignals.S s) {
        if (s.textBlobs >= 20 || s.flat >= 0.3) return false;
        if (s.contrast < 16 && !s.page()) return true;                     // nothing in the picture (a lightly written page is not "nothing")
        if (s.meanLuma < 25 && s.contrast < 30) return true;               // dark
        // shaken: no sharp detail anywhere. Both the picture as a whole and its sharpest parts must be soft: a small sharp
        // subject on a blurred background (a flower, portrait mode) is a good photo, not a shaken one
        return s.sharp >= 0 && s.sharp < SHAKEN && s.meanLuma > 25 && (s.peakSharp < 0 || s.peakSharp < SHAKEN_PEAK);
    }

    /**
     * Could be a card or a sheet of paper that fills only part of the photo, with some print on it: plain bright paper
     * and a few marks in lines. Too little for the page check; the sorter looks for faces on these (an ID card has one).
     */
    public static boolean cardCandidate(ImageSignals.S s) {
        return s.paper >= CARD_PAPER && s.textLines >= 2 && s.textBlobs >= 8;
    }

    /**
     * A card or paper held up or lying in a photo, worth reading the text of: an ID card (a face on it), or a letter
     * or slip with at least three lines of print. f.faces must be set (-1 = not checked counts as no face).
     */
    public static boolean cardLike(FileItem f, ImageSignals.S s) {
        return cardCandidate(s) && (f.faces > 0 || s.textLines >= CARD_LINES && s.textBlobs >= CARD_MARKS);
    }

    /** Read only because of a face on a card: the text may then only say "ID document"; anything else keeps it a photo of a person. */
    static boolean onlyForId(FileItem f, ImageSignals.S s) {
        return f.faces > 0 && cardLike(f, s) && !worthReadingBesidesCard(f, s) && !(s.textLines >= CARD_LINES && s.textBlobs >= CARD_MARKS);
    }
    static final double CARD_PAPER = 0.2;
    static final int CARD_LINES = 3, CARD_MARKS = 12;

    public static boolean isScreenshot(FileItem f) {
        String n = f.rel.toLowerCase(Locale.ROOT);
        return "screenshot".equals(f.area) || n.contains("screenshot");
    }

    public static boolean isCamera(FileItem f) { return "camera".equals(f.area); }

    /** Pictures worth reading the text of: screenshots, downloads, chat images, and photos that show text or paper. */
    public static boolean worthReading(FileItem f, ImageSignals.S s) {
        if (worthReadingBesidesCard(f, s)) return true;
        return s != null && !accidental(s) && cardLike(f, s);  // a card or paper held up in a photo (ID cards, letters)
    }

    static boolean worthReadingBesidesCard(FileItem f, ImageSignals.S s) {
        if (s == null || accidental(s)) return false;
        if (isScreenshot(f) || "download".equals(f.area) || f.area.startsWith("wa_") || "pictures".equals(f.area) || "document".equals(f.area)) return true;
        if (s.flat >= 0.15) return true;                        // paper, screens, printed pages photographed straight
        if (s.page()) return true;                              // a page of paper, also in dim light (rare, so cheap)
        return s.textBlobs >= 60 && s.textLines >= 4;
    }

    /** Pictures that are sorted at all (photos and images people look at; not app caches or thumbnails). */
    public static boolean sortable(FileItem f) {
        if (f.type == null) return false;
        boolean img = f.type.equals("jpeg") || f.type.equals("png") || f.type.equals("webp") || f.type.equals("heic");
        if (!img) return false;
        String a = f.area;
        return a.equals("camera") || a.equals("screenshot") || a.equals("pictures") || a.equals("download") || a.equals("document")
                || a.equals("wa_image") || a.equals("wa_sent") || a.equals("telegram_media") || a.equals("user_other") || a.equals("wa_status");
    }
}
