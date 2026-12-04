package com.storageplanner.test;

import com.storageplanner.core.*;

import java.io.File;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/**
 * PDFs (PdfCheck): what kind of paper from the name and the text on page 1, each kind's time limit in the rules, and
 * important papers never suggested for removal. Invented names and text only.
 */
public final class PdfCheckTest {
    static int checks, fails;
    static final long NOW = 1795000000000L, DAY = 86400000L;

    static void check(String what, boolean ok) {
        checks++;
        if (!ok) { fails++; System.out.println("FAIL " + what); }
    }

    static TextRules.Words words(String text) {
        TextRules.Words w = new TextRules.Words();
        for (String s : text.split("\\s+")) if (!s.isEmpty()) w.add(s, 90);
        return w;
    }

    static FileItem pdf(String rel, String area, double ageDays, String kind, long date) {
        FileItem f = new FileItem(rel, "/sd/" + rel, 2000000, NOW - (long) (ageDays * DAY));
        f.area = area; f.type = "pdf"; f.category = kind; f.catDate = date; f.pdfVersion = PdfCheck.VERSION;
        return f;
    }

    static FileItem sized(FileItem f, long size) {
        FileItem g = new FileItem(f.rel, f.abs, size, f.mtime);
        g.area = f.area; g.type = f.type; g.category = f.category; g.catDate = f.catDate; g.pdfVersion = f.pdfVersion;
        g.pdfScan = f.pdfScan; g.pdfPages = f.pdfPages;
        return g;
    }

    static FinalPlan.Entry entry(List<FinalPlan.Entry> l, FileItem f) { for (FinalPlan.Entry e : l) if (e.file == f) return e; return null; }

    public static void main(String[] a) throws Exception {
        // ---- names
        check("a boarding pass by name", PhotoCategory.TICKET.equals(PdfCheck.fromName("BoardingPass_DEL-BOM.pdf")));
        check("an e-ticket by name", PhotoCategory.TICKET.equals(PdfCheck.fromName("e-ticket 4211.pdf")));
        check("a receipt by name", PhotoCategory.PAYMENT.equals(PdfCheck.fromName("Payment_Receipt_0012.pdf")));
        check("an invoice by name", PhotoCategory.BILL.equals(PdfCheck.fromName("Invoice-889.pdf")));
        check("a certificate by name is important", PdfCheck.IMPORTANT.equals(PdfCheck.fromName("Degree Certificate.pdf")));
        check("an insurance policy invoice is important (important wins)", PdfCheck.IMPORTANT.equals(PdfCheck.fromName("insurance_policy_invoice.pdf")));
        check("a plain name says nothing", PdfCheck.fromName("week3_0091.pdf") == null);
        check("a notes name is reading material", PdfCheck.READING.equals(PdfCheck.fromName("notes_week3.pdf")));
        check("words inside other words do not count ('panorama' is not PAN, 'billion' not a bill)",
                PdfCheck.fromName("panorama billion.pdf") == null);

        check("joined words in a name are split (AccountStatement_Nov2026)", PdfCheck.IMPORTANT.equals(PdfCheck.fromName("AccountStatement_Nov2026.pdf")));
        check("e-stmt is a statement", PdfCheck.IMPORTANT.equals(PdfCheck.fromName("e-stmt_0423.pdf")));

        // ---- text on page 1
        TextRules.Verdict t = PdfCheck.judge("doc123.pdf", words("Indian Railways ERS Electronic Reservation Slip PNR 4412345678 Train No 12951 "
                + "Date of Journey 12-Mar-2026 Coach B2 Berth 33 Boarding at NDLS"), 0.71, NOW);
        check("a train ticket from its text, with its date (" + t.kind + ")", PhotoCategory.TICKET.equals(t.kind) && t.date > 0);
        TextRules.Verdict p = PdfCheck.judge("download (3).pdf", words("Payment successful Paid to Example Store Rs. 1,250.00 "
                + "Transaction ID 000111 UPI transaction successful on 02/01/2026"), 0.71, NOW);
        check("a payment receipt from its text (" + p.kind + ")", PhotoCategory.PAYMENT.equals(p.kind));
        TextRules.Verdict m = PdfCheck.judge("scan0001.pdf", words("This is to certify that the candidate has passed the examination "
                + "conducted by the Board of Secondary Education Statement of Marks Grade card"), 0.71, NOW);
        check("a mark sheet from its text is important (" + m.kind + ")", PdfCheck.IMPORTANT.equals(m.kind));
        TextRules.Verdict pol = PdfCheck.judge("doc.pdf", words("Policy Schedule Policy Number 1234 Sum Assured Rs 5,00,000 Premium Rs 12,000.00 "
                + "Insured name Example Person Due date 01/04/2026 Invoice amount 12,000.00"), 0.71, NOW);
        check("a policy schedule with amounts is important, not a bill (" + pol.kind + ")", PdfCheck.IMPORTANT.equals(pol.kind));
        TextRules.Verdict n = PdfCheck.judge("ticket.pdf", words("Lecture notes chapter three on rivers and mountains of the region with "
                + "many more words about geography and history so it is a document page with no ticket words at all here"), 0.71, NOW);
        check("plain text: the name decides (" + n.kind + ")", PhotoCategory.TICKET.equals(n.kind));
        TextRules.Verdict warr = PdfCheck.judge("inv.pdf", words("Tax Invoice Invoice No 77 Bill to Example Person Total Rs 9,999.00 "
                + "Warranty card valid for 2 years from the date of purchase"), 0.71, NOW);
        check("a warranty card that reads like an invoice is important (" + warr.kind + ")", PdfCheck.IMPORTANT.equals(warr.kind));
        TextRules.Verdict irctc = PdfCheck.judge("irctc.pdf", words("Electronic Reservation Slip PNR 4412345678 Train No 12951 Date of Journey "
                + "12-Mar-2026 Coach B2 Berth 33 Travel insurance policy number 1234 insured premium Rs 0.45"), 0.71, NOW);
        check("a ticket's travel insurance does not make it important (" + irctc.kind + ")", PhotoCategory.TICKET.equals(irctc.kind));
        TextRules.Verdict weak = PdfCheck.judge("ticket_receipt_policy.pdf", words("Electronic Reservation Slip PNR 4412345678 Train No 12951 "
                + "Date of Journey 12-Mar-2026 Coach B2 Berth 33"), 0.71, NOW);
        check("a weak important name (policy) loses to a clear ticket (" + weak.kind + ")", PhotoCategory.TICKET.equals(weak.kind));
        TextRules.Verdict lab = PdfCheck.judge("x.pdf", words("Laboratory report for the patient: haemoglobin 13.2 not valid for medico legal purposes "
                + "OTP 123456 do not share"), 0.71, NOW);
        check("a lab report that says 'valid for' is not a one-time code (" + lab.kind + ")", PdfCheck.IMPORTANT.equals(lab.kind));
        TextRules.Verdict us = PdfCheck.judge("x.pdf", words("Boarding pass PNR ABC123 Gate 12 Seat 14C Date March 12, 2026 Flight EX 101"), 0.71, NOW);
        check("a month-first date is read (March 12, 2026)", PhotoCategory.TICKET.equals(us.kind) && us.date > 0);
        check("an unopenable PDF with a plain name is unread (kept)", PdfCheck.UNREAD.equals(PdfCheck.judgeRead("doc_2211.pdf", false, null, null, null, 0.71, NOW).kind));
        check("an unopenable PDF with a telling name goes by its name", PhotoCategory.TICKET.equals(PdfCheck.judgeRead("eticket.pdf", false, null, null, null, 0.71, NOW).kind));
        TextRules.Words junk = new TextRules.Words();
        for (int i = 0; i < 40; i++) junk.add("x" + i, 20);
        check("mostly unreadable text is unread", PdfCheck.UNREAD.equals(PdfCheck.judgeRead("scan.pdf", true, junk, null, null, 0.71, NOW).kind));
        TextRules.Words styled = new TextRules.Words();
        for (int i = 0; i < 100; i++) styled.add("x" + i, 20);
        for (int i = 0; i < 20; i++) styled.add("word" + i, 92);
        check("a designed page with 20 clear words of 120 is not unread (2.7.0 regression)",
                !PdfCheck.UNREAD.equals(PdfCheck.judgeRead("brochure_x.pdf", true, styled, null, null, 0.71, NOW).kind)
                && !PdfCheck.UNREAD.equals(PdfCheck.judgeRead("x.pdf", true, styled, null, null, 0.71, NOW).kind));
        TextRules.Words empty = new TextRules.Words(), clear = words("This is to certify that Example Person has passed the examination of the Board of Education");
        check("page 1 empty, greyscale reads: greyscale decides", PdfCheck.IMPORTANT.equals(PdfCheck.judgeRead("a.pdf", true, empty, clear, null, 0.71, NOW).kind));
        check("cover page, agreement on page 2: page 2 decides", PdfCheck.IMPORTANT.equals(PdfCheck.judgeRead("b.pdf", true, words("Cover"), null,
                words("This rent agreement is made between the lessor and the lessee hereinafter called the tenant"), 0.71, NOW).kind));
        StringBuilder longPage = new StringBuilder();
        for (int i = 0; i < 50; i++) longPage.append("word").append(i).append(' ');
        TextRules.Words full = words(longPage.toString());
        check("page 2 is not used when page 1 says enough (50 clear words)", PdfCheck.chosen(full, null, words("anything")) == full);
        FileItem unread = pdf("Download/doc_2211.pdf", "download", 400, PdfCheck.UNREAD, 0);
        check("an unread PDF is never an old download", FinalPlan.KEEP.equals(PdfCheck.decide(unread, RuleSet.defaults(), NOW).action));
        TextRules.Verdict voucher = PdfCheck.judge("BookingVoucher-EX0000123.pdf", words("Booking Id: EX0000123 Booking Voucher PNR: 0000123456 "
                + "Hotel Confirmation Number : 0000123456 Example Business Hotel 1-Night Stay Check-in Check-out Mon, 04 May 2026 Tue, 05 May 2026 "
                + "2 Guests Paid Amount INR 3,182 This booking is non-refundable. Passport, Driving License, Govt. ID and Aadhaar are accepted as ID proof(s)."), 0.71, NOW);
        check("a hotel voucher listing ID proofs is a booking, with its check-out date (" + voucher.kind + ")",
                PhotoCategory.TICKET.equals(voucher.kind) && voucher.date > 0);
        TextRules.Verdict aadhaarLetter = PdfCheck.judge("x.pdf", words("Government of India Unique Identification Authority of India Enrolment No: 0000/00000/00000 "
                + "Your Aadhaar No.: 0000 0000 0000 DOB: 01/01/1990 MALE / Male"), 0.71, NOW);
        check("a real Aadhaar letter is still an ID (" + aadhaarLetter.kind + ")", PhotoCategory.ID.equals(aadhaarLetter.kind));
        TextRules.Verdict none = PdfCheck.judge("report_2026.pdf", null, 0.71, NOW);
        check("no text, important name: important", PdfCheck.IMPORTANT.equals(none.kind));
        check("no text, plain name: a document", PhotoCategory.DOCUMENT.equals(PdfCheck.judge("abc.pdf", null, 0.71, NOW).kind));

        // ---- rules: each kind's time limit; important papers stay
        FileItem oldTicket = pdf("Download/eticket.pdf", "download", 40, PhotoCategory.TICKET, NOW - 30 * DAY);
        FileItem newTicket = pdf("Download/eticket2.pdf", "download", 2, PhotoCategory.TICKET, NOW + 5 * DAY);
        FileItem oldBill = pdf("Documents/invoice.pdf", "document", 120, PhotoCategory.BILL, 0);
        FileItem newBill = pdf("Documents/invoice2.pdf", "document", 30, PhotoCategory.BILL, 0);
        FileItem cert = pdf("Download/certificate.pdf", "download", 400, PdfCheck.IMPORTANT, 0);         // an old download, but important
        FileItem certCopy = pdf("WhatsApp/Media/WhatsApp Documents/certificate.pdf", "wa_doc", 300, PdfCheck.IMPORTANT, 0);
        cert.sha256 = certCopy.sha256 = "same";
        FileItem plain = pdf("Download/notes.pdf", "download", 400, PhotoCategory.DOCUMENT, 0);
        FileItem waiting = pdf("Download/eticket3.pdf", "download", 400, PhotoCategory.TICKET, NOW - 300 * DAY);
        waiting.pending = true;
        Scanner.Result r = new Scanner.Result();
        r.now = NOW;
        r.files.add(oldTicket); r.files.add(newTicket); r.files.add(oldBill); r.files.add(newBill);
        r.files.add(cert); r.files.add(certCopy); r.files.add(plain); r.files.add(waiting);
        UnitBuilder ub = new UnitBuilder(r, new Estimates(), 34, RuleSet.defaults());
        Map<String, Unit> units = new HashMap<String, Unit>();
        for (Unit u : ub.units) units.put(u.id, u);
        List<FinalPlan.Entry> l = FinalPlan.build(r.files, units, new HashMap<String, String>(), new HashSet<String>(), new HashMap<String, String>());
        check("a ticket a month past its date is removed, in the papers pile",
                FinalPlan.DELETE.equals(entry(l, oldTicket).action) && Piles.PAPERS.equals(Piles.of(entry(l, oldTicket))));
        check("a ticket for next week stays", !FinalPlan.DELETE.equals(entry(l, newTicket).action));
        check("a bill 4 months old is removed", FinalPlan.DELETE.equals(entry(l, oldBill).action));
        check("a bill 1 month old stays", !FinalPlan.DELETE.equals(entry(l, newBill).action));
        FinalPlan.Entry c1 = entry(l, cert), c2 = entry(l, certCopy);
        int certsRemoved = (FinalPlan.DELETE.equals(c1.action) ? 1 : 0) + (FinalPlan.DELETE.equals(c2.action) ? 1 : 0);
        check("an important paper: one copy stays, only its identical copy may go (" + c1.action + ", " + c2.action + ")",
                certsRemoved <= 1 && (certsRemoved == 0 || Piles.COPIES.equals(Piles.of(FinalPlan.DELETE.equals(c1.action) ? c1 : c2))));
        check("an important paper is never an old download", !(FinalPlan.DELETE.equals(c1.action) && !Piles.COPIES.equals(Piles.of(c1))));
        check("a plain PDF in Download 400 days old is an old download", Piles.DOWNLOADS.equals(Piles.of(entry(l, plain))));
        check("a PDF not looked at yet gets no suggestion", entry(l, waiting) == null || !FinalPlan.DELETE.equals(entry(l, waiting).action));
        check("reasons in plain words", Piles.why(entry(l, oldTicket)).contains("ticket") && Piles.why(entry(l, plain)).contains("changed"));

        // ---- the Lab's verdict for one PDF (PdfCheck.decide), as the analysis would give it
        PdfCheck.Decision v1 = PdfCheck.decide(pdf("Download/x.pdf", "download", 40, PhotoCategory.TICKET, NOW - 30 * DAY), RuleSet.defaults(), NOW);
        check("lab: a past ticket is removed, in the papers pile (" + v1.action + ", " + v1.pile + ")",
                FinalPlan.DELETE.equals(v1.action) && Piles.title(Piles.PAPERS).equals(v1.pile) && v1.why.contains("passed") && !v1.protectedPaper);
        PdfCheck.Decision v2 = PdfCheck.decide(pdf("Download/c.pdf", "download", 400, PdfCheck.IMPORTANT, 0), RuleSet.defaults(), NOW);
        check("lab: an old important download is kept and says so (" + v2.action + ")", FinalPlan.KEEP.equals(v2.action) && v2.protectedPaper);
        PdfCheck.Decision v3 = PdfCheck.decide(pdf("Documents/b.pdf", "document", 10, PhotoCategory.BILL, 0), RuleSet.defaults(), NOW);
        check("lab: a new bill is kept, nothing applies", FinalPlan.KEEP.equals(v3.action) && !v3.protectedPaper);

        // ---- large PDFs (2.6): reading material by content, old big downloads, scans made smaller; important papers stay
        TextRules.Verdict book = PdfCheck.judge("x.pdf", words("Table of Contents Chapter 1 Introduction Chapter 2 Methods ISBN 000-0-00-000000-0 "
                + "Second Edition All rights reserved Published by Example Press"), 0.71, NOW);
        check("a book is reading material (" + book.kind + ")", PdfCheck.READING.equals(book.kind));
        TextRules.Verdict manual = PdfCheck.judge("x.pdf", words("User Manual Safety instructions Quick start guide Contents Cleaning and care"), 0.71, NOW);
        check("a user manual is reading material (" + manual.kind + ")", PdfCheck.READING.equals(manual.kind));
        TextRules.Verdict letter = PdfCheck.judge("x.pdf", words("Dear Example Person, thank you for your letter about the meeting next week. "
                + "We will discuss the plan and the budget with the team."), 0.71, NOW);
        check("a plain letter is not reading material (" + letter.kind + ")", PhotoCategory.DOCUMENT.equals(letter.kind));
        FileItem bigBook = pdf("Documents/book.pdf", "document", 40, PdfCheck.READING, 0);
        bigBook = sized(bigBook, 50L << 20);
        PdfCheck.Decision bb = PdfCheck.decide(bigBook, RuleSet.defaults(), NOW);
        check("a 50 MB book 40 days old is removed, in Large PDFs (" + bb.action + ", " + bb.pile + ")",
                FinalPlan.DELETE.equals(bb.action) && Piles.title(Piles.BIG_PDFS).equals(bb.pile));
        check("the same book 20 days old stays", FinalPlan.KEEP.equals(PdfCheck.decide(sized(pdf("Documents/b2.pdf", "document", 20, PdfCheck.READING, 0), 50L << 20), RuleSet.defaults(), NOW).action));
        check("a 2 MB book is not large: it stays", FinalPlan.KEEP.equals(PdfCheck.decide(pdf("Documents/b3.pdf", "document", 400, PdfCheck.READING, 0), RuleSet.defaults(), NOW).action));
        long was = PdfCheck.largeBytes;
        PdfCheck.largeBytes = 100L << 20;
        check("with 'large' set to 100 MB in Settings, the 50 MB book stays", FinalPlan.KEEP.equals(PdfCheck.decide(bigBook, RuleSet.defaults(), NOW).action));
        PdfCheck.largeBytes = was;
        check("a large plain PDF in Download, 200 days old, is removed",
                FinalPlan.DELETE.equals(PdfCheck.decide(sized(pdf("Download/big.pdf", "download", 200, PhotoCategory.DOCUMENT, 0), 30L << 20), RuleSet.defaults(), NOW).action));
        check("the same in Documents (your own folder) stays",
                FinalPlan.KEEP.equals(PdfCheck.decide(sized(pdf("Documents/big.pdf", "document", 200, PhotoCategory.DOCUMENT, 0), 30L << 20), RuleSet.defaults(), NOW).action));
        check("a large old important paper stays",
                FinalPlan.KEEP.equals(PdfCheck.decide(sized(pdf("Download/deed.pdf", "download", 900, PdfCheck.IMPORTANT, 0), 60L << 20), RuleSet.defaults(), NOW).action));
        FileItem scanBig = sized(pdf("Documents/scan.pdf", "document", 10, PdfCheck.IMPORTANT, 0), 40L << 20);
        scanBig.pdfScan = 1; scanBig.pdfPages = 12;
        PdfCheck.Decision sb = PdfCheck.decide(scanBig, RuleSet.defaults(), NOW);
        check("a large scan (even an important one) is made smaller, never removed (" + sb.action + ")",
                FinalPlan.COMPRESS.equals(sb.action) && sb.why.contains("12 pages"));
        FileItem mag = sized(pdf("Download/x.pdf", "download", 10, PhotoCategory.DOCUMENT, 0), 70L << 20);
        mag.pdfScan = 2; mag.pdfPages = 16;
        PdfCheck.Decision md = PdfCheck.decide(mag, RuleSet.defaults(), NOW);
        check("a large picture-heavy magazine is made smaller, and says its text becomes pictures (" + md.action + ")",
                FinalPlan.COMPRESS.equals(md.action) && md.why.contains("selected or searched") && md.why.contains("16 pages"));
        FileItem impPics = sized(pdf("Documents/deed_scan.pdf", "document", 900, PdfCheck.IMPORTANT, 0), 40L << 20);
        impPics.pdfScan = 2;
        check("a large picture-heavy important paper is made smaller, never removed",
                FinalPlan.COMPRESS.equals(PdfCheck.decide(impPics, RuleSet.defaults(), NOW).action));
        TextRules.Verdict magText = PdfCheck.judge("x.pdf", words("Inside this issue: cover story, editorial and more. Subscribe today"), 0.71, NOW);
        check("magazine words make reading material (" + magText.kind + ")", PdfCheck.READING.equals(magText.kind));
        check("a magazine name is reading material when the page says nothing", PdfCheck.READING.equals(PdfCheck.judge("Travel_Magazine_Jan.pdf",
                words("Escape to the hills"), 0.71, NOW).kind));
        check("a ticket named 'guide' is still a ticket", PhotoCategory.TICKET.equals(PdfCheck.judge("trip_guide.pdf", words("Electronic Reservation Slip PNR 4412345678 "
                + "Train No 12951 Date of Journey 12-Mar-2026 Coach B2 Berth 33"), 0.71, NOW).kind));
        FileItem scanSmall = pdf("Documents/scan2.pdf", "document", 10, PhotoCategory.DOCUMENT, 0);
        scanSmall.pdfScan = 1;
        check("a 2 MB scan is not large: left as it is", FinalPlan.KEEP.equals(PdfCheck.decide(scanSmall, RuleSet.defaults(), NOW).action));

        // ---- a scan: PDFs anywhere get their type and a kind from the name (no renderer on the desktop)
        File dev = Files.createTempDirectory("pdfs").toFile(), sd = new File(dev, "sdcard");
        new File(dev, "meta").mkdirs();
        Files.write(new File(dev, "meta/usagestats.json").toPath(), "{}".getBytes());
        byte[] body = ("%PDF-1.4\n% invented test file\n" + "x".repeat(6000)).getBytes();
        File d1 = new File(sd, "Documents/Boarding Pass.pdf"), d2 = new File(sd, "Documents/Passport scan.pdf");
        d1.getParentFile().mkdirs();
        Files.write(d1.toPath(), body);
        Files.write(d2.toPath(), (new String(body) + "y").getBytes());
        File small = new File(sd, "Download/eticket_small.pdf");
        small.getParentFile().mkdirs();
        Files.write(small.toPath(), ("%PDF-1.4\n% small\n" + "x".repeat(20000)).getBytes());
        Scanner.Options o = new Scanner.Options();
        o.checkpointMs = 0;
        Scanner.Result sr = Scanner.scan(new JvmPlatform(dev.getPath()), new Scanner.Progress() {
            public void update(String s, int d, int tt) {}
            public boolean cancelled() { return false; }
        }, o);
        Map<String, FileItem> by = new HashMap<String, FileItem>();
        for (FileItem f : sr.files) by.put(f.rel, f);
        FileItem s1 = by.get("Documents/Boarding Pass.pdf"), s2 = by.get("Documents/Passport scan.pdf");
        check("a PDF in Documents is typed pdf and judged by name (" + (s1 == null ? null : s1.type + " " + s1.category) + ")",
                s1 != null && "pdf".equals(s1.type) && PhotoCategory.TICKET.equals(s1.category) && !s1.pending);
        check("a passport scan is important", s2 != null && PdfCheck.IMPORTANT.equals(s2.category));
        FileItem s3 = by.get("Download/eticket_small.pdf");
        check("a PDF under 100 KB is not looked inside: its name decides, nothing pending (" + (s3 == null ? null : s3.category) + ")",
                s3 != null && PhotoCategory.TICKET.equals(s3.category) && !s3.pending && s3.pdfVersion == PdfCheck.VERSION && s3.pdfScan == 0);

        // ---- saved and loaded
        ResultStore.Saved sv = new ResultStore.Saved();
        sv.result = sr; sv.est = new Estimates();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        ResultStore.write(out, sv, ResultStore.VERSION);
        FileItem back = null;
        for (FileItem f : ResultStore.read(new java.io.ByteArrayInputStream(out.toByteArray())).result.files) if (f.rel.equals(s1.rel)) back = f;
        check("saved: kind and version come back", back != null && PhotoCategory.TICKET.equals(back.category) && back.pdfVersion == s1.pdfVersion);

        System.out.println("PdfCheckTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }
}
