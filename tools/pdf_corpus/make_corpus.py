"""Builds a corpus of invented test PDFs for the PDF classifier (core/PdfCheck) and a manifest of what each one is.

Every name, number, address and amount is invented (Example Person, 1234...). Writes <out>/pdfs/*.pdf and
<out>/manifest.tsv with, per PDF: the expected kind, the kinds also accepted, the date the plan should read on it,
and the expected plan action for each file age (2, 40, 120, 400 days) and area (download, document, wa_doc).

usage: make_corpus.py <out dir>
Needs reportlab, pypdf, Pillow, numpy, pdftoppm (poppler) and, for the Hindi pages, Playwright's Chromium.
Then: run_ocr.py <out dir> (page 1 drawn and read as on the phone), then jvmtest PdfCorpusTest <out dir>.
"""
import datetime, io, os, random, subprocess, sys, tempfile

import numpy as np
from PIL import Image, ImageFilter
from pypdf import PdfReader, PdfWriter
from reportlab.graphics import renderPDF
from reportlab.graphics.barcode.qr import QrCodeWidget
from reportlab.graphics.shapes import Drawing
from reportlab.lib.pagesizes import A4, landscape
from reportlab.lib.units import mm
from reportlab.lib.utils import ImageReader
from reportlab.pdfgen import canvas

# the date the plan is evaluated on (PdfCorpusTest reads it from the manifest): 2 Dec 2026, 12:00 UTC
NOW = datetime.datetime(2026, 12, 2, 12, tzinfo=datetime.timezone.utc)
NOW_MS = int(NOW.timestamp() * 1000)
DAY_MS = 86400000
AGES = [2, 40, 120, 400]
AREAS = ["download", "document", "wa_doc"]

TICKET, PAYMENT, RECEIPT, BILL, OTP, IMPORTANT, ID, DOCUMENT = "ticket", "payment", "receipt", "bill", "otp", "important", "id", "document"
MONEY = {PAYMENT, RECEIPT, BILL}

random.seed(7)
np.random.seed(7)


# ------------------------------------------------------------------ drawing helpers
def text_page(c, lines, size=11, x=50, top=None, leading=None, font="Helvetica", width=None):
    """Lines of text from the top; a line starting with '#' is a bold heading, '##' a bigger one."""
    pw, ph = c._pagesize
    y = (top if top is not None else ph - 60)
    lead = leading or size * 1.45
    for ln in lines:
        f, s = font, size
        if ln.startswith("##"):
            f, s, ln = "Helvetica-Bold", size + 6, ln[2:].strip()
        elif ln.startswith("#"):
            f, s, ln = "Helvetica-Bold", size + 2, ln[1:].strip()
        c.setFont(f, s)
        for part in wrap(ln, f, s, (width or pw - 2 * x)):
            c.drawString(x, y, part)
            y -= lead if s == size else s * 1.5
    return y


def wrap(text, font, size, width):
    from reportlab.pdfbase.pdfmetrics import stringWidth
    if not text:
        return [""]
    out, cur = [], ""
    for w in text.split(" "):
        t = (cur + " " + w).strip()
        if stringWidth(t, font, size) > width and cur:
            out.append(cur)
            cur = w
        else:
            cur = t
    out.append(cur)
    return out


def simple_pdf(path, pages, pagesize=A4, size=11, **kw):
    """pages: list of line lists (one per page)."""
    c = canvas.Canvas(path, pagesize=pagesize)
    c.setTitle("Invented test document")
    for lines in pages:
        text_page(c, lines, size=size, **kw)
        c.showPage()
    c.save()


def raster(pdf_path, dpi=150):
    with tempfile.TemporaryDirectory() as d:
        subprocess.run(["pdftoppm", "-f", "1", "-l", "1", "-r", str(dpi), "-png", pdf_path, os.path.join(d, "p")], check=True)
        f = [x for x in os.listdir(d) if x.endswith(".png")][0]
        return Image.open(os.path.join(d, f)).convert("RGB")


def scanned(src_pdf, out_pdf, angle=1.5, noise=18, tint=(236, 232, 222), blur=0.6, dpi=150, quality=70):
    """A scan of a printed page: rasterised, on off-white paper, slightly turned, noisy and soft, embedded as a JPEG."""
    im = raster(src_pdf, dpi)
    a = np.asarray(im).astype(np.float32)
    paper = np.array(tint, np.float32)
    a = a / 255.0 * paper                                   # white -> paper colour, ink stays dark
    a += np.random.normal(0, noise, a.shape)
    im = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8))
    im = im.rotate(angle, resample=Image.BICUBIC, expand=True, fillcolor=(70, 70, 70))
    if blur:
        im = im.filter(ImageFilter.GaussianBlur(blur))
    buf = io.BytesIO()
    im.save(buf, "JPEG", quality=quality)
    buf.seek(0)
    c = canvas.Canvas(out_pdf, pagesize=A4)
    c.drawImage(ImageReader(buf), 0, 0, A4[0], A4[1])
    c.showPage()
    c.save()


def html_pdf(path, html, landscape_page=False):
    """Prints HTML to PDF with Chromium (real text shaping, for Devanagari)."""
    from playwright.sync_api import sync_playwright
    with sync_playwright() as p:
        b = p.chromium.launch()
        pg = b.new_page()
        pg.set_content(html)
        pg.pdf(path=path, format="A4", landscape=landscape_page, print_background=True)
        b.close()


# ------------------------------------------------------------------ the cases
CASES = []


def case(cid, name, kind, group, note, date=None, accept=()):
    """Registers a case; the decorated function writes the PDF to the path it is given."""
    def reg(fn):
        CASES.append(dict(id=cid, name=name, kind=kind, accept=[kind] + list(accept), date=date, group=group, note=note, make=fn))
        return fn
    return reg


def d(y, m, dd):
    return datetime.date(y, m, dd)


# ---- reusable page texts
def train_lines(journey="12-Mar-2026", booked="02-Mar-2026", insurance=False):
    l = ["##Electronic Reservation Slip (ERS)", "Indian Railways - Example Rail Booking (IRCTC e-ticket)",
         "PNR No: 4412345678      Train No./Name: 12345 / EXAMPLE EXPRESS", "Booked From: EXAMPLE JN (EXJ)    To: SAMPLE CITY (SPC)",
         "Date of Journey: " + journey + "    Departure: 06:15    Arrival: 18:40", "Quota: GENERAL (GN)    Class: AC 3 TIER (3A)",
         "#Passenger Details", "1. EXAMPLE PERSON   Age 30   M   Booking Status CNF/B2/33   Current Status CNF Coach B2 Berth 33 LOWER",
         "Transaction ID: 100012345678    Date of Booking: " + booked, "Ticket Fare: Rs. 1,250.00   Convenience Fee: Rs. 17.70",
         "Total Fare (all inclusive): Rs. 1,267.70"]
    if insurance:
        l += ["#Travel Insurance Details", "Travel insurance opted: Yes. Insurance Company: Example General Insurance Ltd.",
              "Policy No: 0000-1234-5678. Premium: Rs. 0.45 per passenger (inclusive of GST). Insured passengers: 1.",
              "The insured passenger may file a claim with the insurer within 4 months of the journey. Sum insured up to Rs. 10,00,000.",
              "Nominee details can be updated on the insurance company's website using the policy number."]
    l += ["Please carry a valid photo ID during the journey. This ticket is booked on a personal user ID.",
          "IRCTC Customer Care: 0000-000-0000"]
    return l


def flight_lines(date_txt="12 Mar 2026"):
    return ["##BOARDING PASS", "Example Airways   Web check-in", "Passenger: EXAMPLE PERSON / MR", "Flight: EX 123    Date: " + date_txt,
            "From: SAMPLE CITY (SMP) Terminal 1    To: EXAMPLE TOWN (EXT)", "Departure: 07:45    Boarding Time: 07:00    Gate: 14",
            "Seat: 12A    Sequence No: 045    Zone: 2", "PNR: ABC1XY    Class: Economy", "Gate closes 25 minutes before departure.",
            "Carry a valid government photo ID. Baggage allowance: 15 kg check-in, 7 kg cabin."]


def upi_lines():
    return ["##Payment successful", "Rs. 1,250.00", "Paid to", "Example Store", "example.store@okexample", "Paid from Example Bank XXXX 1234",
            "UPI transaction ID 612345678901", "Google Pay transaction ID CICAgExample1234", "02 Oct 2026, 7:42 pm",
            "Powered by UPI"]


def marksheet_lines():
    return ["##Board of Secondary Education, Example State", "#Statement of Marks / Grade Card", "Secondary School Examination 2024",
            "Name of Candidate: EXAMPLE PERSON    Roll No: 1234567", "Mother's Name: EXAMPLE PARENT   School: Example Public School",
            "Subject           Theory   Practical   Total   Grade", "English             72        20         92     A1",
            "Mathematics         70        18         88     A2", "Science             65        19         84     A2",
            "Social Science      74        20         94     A1", "Hindi               68        19         87     A2",
            "Result: PASS    Division: FIRST", "This statement of marks is issued subject to the rules of the Board.",
            "Controller of Examinations"]


def agreement_lines():
    return ["##Rent Agreement", "This Rent Agreement is made on this 1st day of April 2026 at Example City",
            "BETWEEN Example Owner, residing at 1 Sample Road, Example City (hereinafter called the LESSOR / LANDLORD)",
            "AND Example Person, residing at 2 Sample Lane, Example City (hereinafter called the LESSEE / TENANT).",
            "WHEREAS the Lessor is the owner of the flat No. 12, Example Apartments, Sample Nagar, Example City,",
            "and the Lessee has requested the Lessor to let out the said premises on rent, NOW THIS AGREEMENT WITNESSETH:",
            "1. The monthly rent is Rs. 10,000/- payable on or before the 5th of each month.",
            "2. The security deposit is Rs. 20,000/-, refundable at the end of the tenancy without interest.",
            "3. The tenancy is for a period of eleven months from 01/04/2026 to 28/02/2027.",
            "4. The Lessee shall not sublet the premises. Electricity and water charges are payable by the Lessee.",
            "IN WITNESS WHEREOF the parties have signed this deed on the date first written above.",
            "Lessor: ______________     Lessee: ______________", "Witness 1: ____________     Witness 2: ____________"]


# ---- 1. text PDFs of each short-lived kind
@case("train_eticket", "IRCTC_eTicket_4412345678.pdf", TICKET, "text", "train ERS with PNR, train no, coach/berth", date=d(2026, 3, 12))
def _(p): simple_pdf(p, [train_lines()])


@case("flight_bp", "BoardingPass_EX123.pdf", TICKET, "text", "flight boarding pass, gate/seat/PNR", date=d(2026, 3, 12))
def _(p): simple_pdf(p, [flight_lines()])


@case("bus_ticket", "bus_booking_7781.pdf", TICKET, "text", "bus e-ticket", date=d(2026, 10, 20))
def _(p):
    simple_pdf(p, [["##Example Travels - Bus e-Ticket", "Booking ID: EXB12345678    Ticket No: TK1234", "Journey Date: 20/10/2026",
                    "From: Sample City  To: Example Town", "Bus No: XX 01 AB 1234   Operator: Example Travels (A/C Sleeper 2+1)",
                    "Boarding Point: Example Bus Stand, Platform 3   Reporting Time: 21:15   Departure: 21:45",
                    "Passenger: Example Person (M, 30)   Seat No: L12", "Total Fare: Rs. 850.00 (inclusive of GST)",
                    "Show this e-ticket with a valid ID at boarding. Cancellation charges apply as per operator policy."]])


@case("movie_ticket", "movie_tickets.pdf", TICKET, "text", "cinema M-ticket", date=d(2026, 11, 8))
def _(p):
    simple_pdf(p, [["##Your tickets", "EXAMPLE MOVIE (UA) - English, 2D", "Example Cinemas: Sample Mall, Example City",
                    "Sat, 08 Nov 2026 | 7:30 PM", "Screen 4    Seats: H11, H12    2 Tickets", "Booking ID: EXMV12345",
                    "Ticket amount Rs. 560.00   Convenience fees Rs. 70.80", "Total Rs. 630.80",
                    "Show this M-Ticket at the entrance. Booking is confirmed. Please reach the venue 20 minutes before show time."]])


@case("upi_receipt", "upi_payment_0012.pdf", PAYMENT, "text", "UPI 'Payment successful' receipt", date=d(2026, 10, 2))
def _(p): simple_pdf(p, [upi_lines()], size=14)


@case("shop_receipt", "receipt_examplemart.pdf", RECEIPT, "text", "narrow thermal-style e-receipt (80 mm wide)", accept=[BILL, PAYMENT])
def _(p):
    lines = ["#EXAMPLE MART", "1 Sample Road, Example City", "GSTIN: 00AAAAA0000A0Z0", "Bill No: 1234   Counter: 2", "Cashier: Example",
             "Date: 14/09/2026 18:22", "------------------------------", "Item          Qty   Price  Amount", "Rice 5kg        1  320.00  320.00",
             "Milk 1L         2   56.00  112.00", "Bread           1   45.00   45.00", "Soap            3   38.00  114.00",
             "------------------------------", "Sub Total               591.00", "CGST 2.5%                14.78", "SGST 2.5%                14.78",
             "Round Off                -0.56", "TOTAL                   620.00", "Cash                    700.00", "Change                   80.00",
             "Thank you, come again!"]
    simple_pdf(p, [lines], pagesize=(80 * mm, 200 * mm), size=8, x=10, font="Courier")


@case("utility_bill", "elec_202611.pdf", BILL, "text", "electricity bill: consumer no, units, due date")
def _(p):
    simple_pdf(p, [["##Example Power Distribution Co. Ltd.", "#Electricity Bill - November 2026", "Consumer No: 000123456789   Name: Example Person",
                    "Address: 2 Sample Lane, Example City", "Bill No: EB-2026-1234   Bill Date: 05/11/2026   Due Date: 20/11/2026",
                    "Billing Period: 01/10/2026 to 31/10/2026", "Meter No: M1234   Previous Reading: 4,210   Present Reading: 4,395",
                    "Units Consumed: 185", "Energy Charges Rs. 1,110.00   Fixed Charges Rs. 120.00   Electricity Duty Rs. 55.50",
                    "Amount Due: Rs. 1,285.50", "Pay before the due date to avoid a late payment surcharge.",
                    "Pay online at example-power.invalid or at any collection counter."]])


@case("tax_invoice", "Invoice_OD123456.pdf", BILL, "text", "online order tax invoice", accept=[RECEIPT])
def _(p):
    simple_pdf(p, [["##Tax Invoice", "Sold By: Example Retail Pvt Ltd, Warehouse 3, Sample Industrial Area, Example City",
                    "GSTIN: 00AAAAA0000A0Z0   PAN No: AAAAA0000A", "Order ID: OD1234567890   Order Date: 10/09/2026",
                    "Invoice Number: EX-INV-1234   Invoice Date: 11/09/2026", "Bill To: Example Person, 2 Sample Lane, Example City",
                    "Ship To: Example Person, 2 Sample Lane, Example City   Place of Supply: Example State",
                    "Description            HSN     Qty   Unit Price   Net Amount   Tax", "Wireless Mouse         8471    1     Rs. 499.00   Rs. 422.88   Rs. 76.12",
                    "USB Cable              8544    2     Rs. 199.00   Rs. 337.30   Rs. 60.70", "Total: Rs. 897.00",
                    "Amount in words: Eight Hundred Ninety-seven only", "Whether tax is payable under reverse charge: No",
                    "Authorized Signatory - Example Retail Pvt Ltd"]])


@case("otp_email", "Gmail - Your verification code.pdf", OTP, "text", "OTP email printed to PDF")
def _(p):
    simple_pdf(p, [["Gmail - Your verification code", "Example Bank <alerts@example-bank.invalid>    Mon, Nov 30, 2026 at 9:14 AM",
                    "To: example.person@example.invalid", "", "Dear Customer,", "Your one-time password (OTP) for login is 482913.",
                    "It is valid for 10 minutes. Do not share this OTP with anyone, including bank staff.",
                    "If you did not request this code, please call us.", "Regards, Example Bank"]])


# ---- 2. important papers
@case("marksheet", "marks_2024.pdf", IMPORTANT, "important", "board mark sheet / grade card")
def _(p): simple_pdf(p, [marksheet_lines()])


@case("degree_cert", "convocation_2025.pdf", IMPORTANT, "important", "university degree certificate")
def _(p):
    simple_pdf(p, [["##Example State University", "", "This is to certify that", "#EXAMPLE PERSON", "has been admitted to the degree of",
                    "#Bachelor of Technology (Computer Science)", "having passed the examination held in May 2025 in First Division with Distinction.",
                    "Given under the seal of the University on 15 August 2025.", "Enrolment No: EX/2021/1234", "Vice-Chancellor        Registrar"]], size=14)


@case("insurance_schedule", "Policy_Schedule_1234.pdf", IMPORTANT, "important", "insurance policy schedule with amounts and a due date")
def _(p):
    simple_pdf(p, [["##Example Life Insurance Co. Ltd.", "#Policy Schedule", "Policy Number: 1234567890   Plan: Example Term Plan",
                    "Policyholder: Example Person   Life Insured: Example Person", "Date of Commencement: 01/04/2024   Sum Assured: Rs. 50,00,000",
                    "Premium Amount: Rs. 12,000.00 (inclusive of GST)   Premium Frequency: Yearly",
                    "Next Premium Due Date: 01/04/2027   Policy Term: 30 years", "Nominee: Example Relative (Spouse)",
                    "Total amount payable: Rs. 12,000.00   Amount due: Rs. 12,000.00", "Please keep this schedule with your policy documents."]])


@case("rent_agreement", "flat_docs.pdf", IMPORTANT, "important", "rent agreement")
def _(p): simple_pdf(p, [agreement_lines()], size=10)


@case("lab_report", "report_cbc.pdf", IMPORTANT, "important", "medical lab report")
def _(p):
    simple_pdf(p, [["##Example Diagnostics Laboratory", "Patient Name: Example Person   Age/Sex: 30 Y / M   Patient ID: P1234",
                    "Referred By: Dr. Example   Sample Collected: 10/11/2026   Report Date: 11/11/2026", "#Complete Blood Count (CBC)",
                    "Test                 Result     Unit         Reference Range", "Haemoglobin          14.2       g/dL         13.0 - 17.0",
                    "Total WBC Count      7,200      cells/cumm   4,000 - 11,000", "Platelet Count       2.5        lakh/cumm    1.5 - 4.1",
                    "Impression: Values within normal limits.", "Pathologist: Dr. Sample, MD   (This report is not valid for medico-legal purposes)"]])


@case("bank_statement", "acct_stmt_oct.pdf", IMPORTANT, "important", "bank account statement")
def _(p):
    simple_pdf(p, [["##Example Bank", "#Statement of Account", "Account Holder: Example Person   Account Number: XXXXXX1234   IFSC: EXMP0001234",
                    "Statement Period: 01/10/2026 to 31/10/2026", "Opening Balance: Rs. 25,000.00",
                    "Date        Narration                       Debit      Credit     Balance", "02/10/2026  UPI/Example Store/1234          1,250.00              23,750.00",
                    "05/10/2026  SALARY EXAMPLE CORP                         50,000.00   73,750.00", "12/10/2026  ATM WDL SAMPLE CITY             5,000.00              68,750.00",
                    "Closing Balance: Rs. 68,750.00", "This is a computer generated statement and does not need a signature."]], size=10)


@case("salary_slip", "Oct2026.pdf", IMPORTANT, "important", "salary slip")
def _(p):
    simple_pdf(p, [["##Example Corp Pvt Ltd", "#Salary Slip for October 2026", "Employee: Example Person   Employee ID: E1234   Designation: Engineer",
                    "Bank A/c: XXXXXX1234   PAN: AAAAA0000A   Days Paid: 31", "Earnings                Amount      Deductions          Amount",
                    "Basic                   25,000.00   Provident Fund      3,000.00", "HRA                     12,500.00   Professional Tax      200.00",
                    "Special Allowance       12,500.00   Income Tax          1,800.00", "Gross Earnings          50,000.00   Total Deductions    5,000.00",
                    "Net Pay: Rs. 45,000.00 (Forty-five thousand only)", "This is a system generated payslip."]])


@case("form16", "F16_AY2026-27.pdf", IMPORTANT, "important", "Form 16 (TDS certificate)", accept=[ID])
def _(p):
    simple_pdf(p, [["##FORM NO. 16", "[See rule 31(1)(a)]", "#PART A", "Certificate under section 203 of the Income-tax Act, 1961 for tax deducted at source on salary",
                    "Name and address of the Employer: Example Corp Pvt Ltd, Example City", "Name and address of the Employee: Example Person, Sample Lane",
                    "PAN of the Deductor: AAAAA0000A   TAN of the Deductor: EXMP00000A", "PAN of the Employee: AAAAA0000A",
                    "Assessment Year: 2026-27   Period with the Employer: 01/04/2025 to 31/03/2026",
                    "Summary of amount paid/credited and tax deducted at source thereon", "Total (Rs.) 6,00,000.00   Tax deducted 21,600.00"]], size=10)


@case("itr_ack", "acknowledgement_ay26.pdf", IMPORTANT, "important", "income tax return acknowledgement (ITR-V)", accept=[ID])
def _(p):
    simple_pdf(p, [["##INDIAN INCOME TAX RETURN ACKNOWLEDGEMENT", "[Where the data of the Return of Income has been transmitted electronically]",
                    "Assessment Year: 2026-27", "Name: EXAMPLE PERSON   PAN: AAAAA0000A", "Form Number: ITR-1   Acknowledgement Number: 123456789012345",
                    "Date of e-filing: 15-07-2026", "Gross Total Income 6,00,000   Total Deductions 50,000   Total Income 5,50,000",
                    "Taxes Paid 21,600   Tax Payable 0   Refund 0", "This return has been digitally signed. Income Tax Department."]])


@case("offer_letter", "Example_Corp_letter.pdf", IMPORTANT, "important", "job offer letter")
def _(p):
    simple_pdf(p, [["##Example Corp Pvt Ltd", "Date: 01/06/2026", "Dear Example Person,", "#Offer Letter",
                    "We are pleased to offer you the position of Software Engineer at Example Corp Pvt Ltd.",
                    "Your annual cost to company will be Rs. 12,00,000. Your date of joining will be 01/07/2026.",
                    "You will be on probation for six months. Please sign and return a copy of this letter as your acceptance.",
                    "Yours sincerely, Example HR Manager"]])


@case("warranty_card", "WC_5521.pdf", IMPORTANT, "important", "warranty card with invoice details (looks bill-like)")
def _(p):
    simple_pdf(p, [["##Example Electronics", "#Warranty Card", "Product: Example Washing Machine 7 kg   Model No: EXW-700   Serial No: SN123456",
                    "Invoice No: INV-1234   Invoice Date: 15/08/2026   Dealer: Example Appliances, Sample Market",
                    "Customer Name: Example Person   Phone: 00000 00000", "Price: Rs. 24,990.00   Amount paid: Rs. 24,990.00",
                    "Warranty Period: 2 years on product, 10 years on motor from the date of invoice.",
                    "Keep this card and the invoice safe. Present both for service under warranty."]])


@case("aadhaar_card", "e_card.pdf", ID, "important", "fake Aadhaar-style card (placeholder number)", accept=[IMPORTANT])
def _(p):
    c = canvas.Canvas(p, pagesize=A4)
    c.setFillColorRGB(1, 0.95, 0.85); c.rect(60, 520, 470, 260, fill=1, stroke=0); c.setFillColorRGB(0, 0, 0)
    text_page(c, ["#Government of India", "Unique Identification Authority of India", "Example Person", "Date of Birth/DOB: 01/01/1990",
                  "MALE", "#1234 5678 9012", "Mera Aadhaar, Meri Pehchaan"], size=13, top=750, x=80)
    c.showPage(); c.save()


@case("pan_card", "pan_e.pdf", ID, "important", "fake PAN-style card (placeholder number)", accept=[IMPORTANT])
def _(p):
    c = canvas.Canvas(p, pagesize=A4)
    c.setFillColorRGB(0.85, 0.92, 1); c.rect(60, 520, 470, 260, fill=1, stroke=0); c.setFillColorRGB(0, 0, 0)
    text_page(c, ["#INCOME TAX DEPARTMENT        GOVT. OF INDIA", "Permanent Account Number Card", "ABCDE1234F", "Name", "EXAMPLE PERSON",
                  "Father's Name", "EXAMPLE PARENT", "Date of Birth", "01/01/1990"], size=13, top=750, x=80)
    c.showPage(); c.save()


# ---- 3. plain documents
LECTURE = ["#Lecture 7: Rivers and Drainage Systems", "Rivers carry water from higher ground to the sea, shaping valleys and plains along the way.",
           "A drainage basin is the area of land drained by a river and its tributaries. The boundary between two basins is a watershed.",
           "Perennial rivers flow all year, fed by rain and melting snow, while seasonal rivers dry up in the hot months.",
           "Erosion, transport and deposition are the three main jobs of a river. In the upper course the valley is narrow and steep.",
           "In the middle course meanders form, and in the lower course the river builds floodplains and deltas.",
           "Exercise: draw a labelled diagram of a meander and explain how an oxbow lake forms over time."]


@case("lecture_notes", "notes_week7.pdf", DOCUMENT, "plain", "lecture notes")
def _(p): simple_pdf(p, [LECTURE])


@case("resume", "Example_Person_Resume.pdf", DOCUMENT, "plain", "resume (app's own name list treats 'resume' as important)", accept=[IMPORTANT])
def _(p):
    simple_pdf(p, [["##EXAMPLE PERSON", "Software Engineer | example.person@example.invalid | 00000 00000", "#Experience",
                    "Example Corp (2022 - present): built data pipelines and internal tools in Java and Python.",
                    "Sample Labs (2020 - 2022): developed Android apps used by small shops.", "#Education",
                    "B.Tech, Computer Science, Example State University, 2020", "#Skills", "Java, Kotlin, Python, SQL, Git, Linux"]])


@case("ebook_chapter", "chapter3.pdf", DOCUMENT, "plain", "novel / e-book chapter")
def _(p):
    para = ("The rain had not stopped for three days when the boat finally reached the village. Mira stood at the bow, watching the "
            "lamps flicker on the far bank, and wondered whether her grandmother would still recognise her after so many years. ")
    simple_pdf(p, [["##Chapter Three", "The River Village"] + [para * 2] * 5], size=12)


@case("manual", "EXW700_manual.pdf", DOCUMENT, "plain", "appliance user manual (mentions warranty and registration)", accept=[IMPORTANT])
def _(p):
    simple_pdf(p, [["##User Manual - Example Washing Machine EXW-700", "#Safety instructions",
                    "Read these instructions carefully before using the appliance. Keep the manual for future reference.",
                    "Do not install the machine outdoors. Connect it to an earthed socket only.", "#Getting started",
                    "1. Remove the transport bolts. 2. Connect the inlet hose. 3. Select a programme and press Start.",
                    "For service, contact your dealer. Product registration helps us provide faster support. See the warranty terms at the end."]])


@case("blank_page", "blank.pdf", DOCUMENT, "plain", "blank page")
def _(p):
    c = canvas.Canvas(p, pagesize=A4); c.showPage(); c.save()


@case("one_word", "draft.pdf", DOCUMENT, "plain", "one word on the page")
def _(p): simple_pdf(p, [["##DRAFT"]], size=40)


# ---- 4. graphical PDFs
@case("scanned_ticket", "IMG_20260310_0001.pdf", TICKET, "graphical", "scanned train ticket: raster, 1.5 deg turn, noise, blur", date=d(2026, 3, 12))
def _(p):
    tmp = p + ".src.pdf"; simple_pdf(tmp, [train_lines()]); scanned(tmp, p); os.remove(tmp)


@case("scanned_ticket_skew", "CamScanner 03-10-2026.pdf", TICKET, "graphical", "phone-scanned ticket: 5 deg turn, heavier noise, low dpi", date=d(2026, 3, 12))
def _(p):
    tmp = p + ".src.pdf"; simple_pdf(tmp, [train_lines()]); scanned(tmp, p, angle=-5, noise=30, blur=1.0, dpi=110, quality=55); os.remove(tmp)


@case("scan_marksheet", "scan0001.pdf", IMPORTANT, "graphical", "scanned mark sheet with a meaningless name")
def _(p):
    tmp = p + ".src.pdf"; simple_pdf(tmp, [marksheet_lines()]); scanned(tmp, p, angle=0.8); os.remove(tmp)


@case("brochure", "flyer.pdf", DOCUMENT, "graphical", "sale brochure: large decorative text over colour")
def _(p):
    c = canvas.Canvas(p, pagesize=A4)
    for i, col in enumerate([(0.9, 0.2, 0.3), (1, 0.6, 0.1), (0.2, 0.5, 0.9)]):
        c.setFillColorRGB(*col); c.rect(0, i * 281, 595, 281, fill=1, stroke=0)
    c.setFillColorRGB(1, 1, 0.6); c.setFont("Helvetica-BoldOblique", 64); c.drawCentredString(297, 650, "MEGA SALE")
    c.setFillColorRGB(1, 1, 1); c.setFont("Helvetica-Bold", 40); c.drawCentredString(297, 420, "UP TO 50% OFF")
    c.setFont("Helvetica", 22); c.drawCentredString(297, 360, "Example Mart, Sample Road")
    c.setFont("Times-BoldItalic", 30); c.drawCentredString(297, 120, "Grand opening weekend!")
    c.showPage(); c.save()


@case("photo_album", "Album_Goa.pdf", DOCUMENT, "graphical", "photo album page, no text")
def _(p):
    c = canvas.Canvas(p, pagesize=A4)
    for k in range(4):
        h, w = 300, 400
        y, x = np.mgrid[0:h, 0:w]
        base = np.random.rand(3) * 255
        a = np.stack([(base[i] + 80 * np.sin(x / (30 + 10 * i) + k) + 60 * np.cos(y / 40)) for i in range(3)], -1)
        a += np.random.normal(0, 12, a.shape)
        im = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(2))
        buf = io.BytesIO(); im.save(buf, "JPEG"); buf.seek(0)
        c.drawImage(ImageReader(buf), 40 + (k % 2) * 270, 450 - (k // 2) * 330, 250, 300)
    c.showPage(); c.save()


@case("chart", "rainfall_chart.pdf", DOCUMENT, "graphical", "bar chart / infographic with few words")
def _(p):
    c = canvas.Canvas(p, pagesize=A4)
    c.setFont("Helvetica-Bold", 20); c.drawString(60, 780, "Monthly Rainfall 2026 (mm)")
    vals = [12, 8, 15, 30, 60, 180, 320, 290, 160, 70, 25, 10]
    for i, v in enumerate(vals):
        c.setFillColorRGB(0.2, 0.4 + i / 30, 0.8); c.rect(70 + i * 40, 200, 28, v * 1.6, fill=1, stroke=0)
        c.setFillColorRGB(0, 0, 0); c.setFont("Helvetica", 9); c.drawString(72 + i * 40, 185, "JFMAMJJASOND"[i])
    c.line(60, 200, 560, 200); c.line(60, 200, 60, 740)
    c.showPage(); c.save()


@case("qr_pass", "Entry Pass QR.pdf", TICKET, "graphical", "QR-code-only event pass (no date)")
def _(p):
    c = canvas.Canvas(p, pagesize=A4)
    q = QrCodeWidget("EXAMPLE-EVENT-PASS-1234-INVENTED"); b = q.getBounds(); s = 300
    dr = Drawing(s, s, transform=[s / (b[2] - b[0]), 0, 0, s / (b[3] - b[1]), 0, 0]); dr.add(q)
    renderPDF.draw(dr, c, 148, 400)
    c.showPage(); c.save()


# ---- 5. hard cases: names
@case("ticket_named_notes", "notes.pdf", TICKET, "name", "flight boarding pass named notes.pdf", date=d(2026, 3, 12))
def _(p): simple_pdf(p, [flight_lines()])


@case("cert_named_invoice", "invoice.pdf", IMPORTANT, "name", "degree certificate named invoice.pdf")
def _(p):
    simple_pdf(p, [["##Example Institute of Technology", "#Certificate of Completion", "This is to certify that Example Person has successfully",
                    "completed the course Data Structures (40 hours) conducted by the Institute from 01/02/2026 to 30/04/2026.",
                    "Certificate No: EIT-2026-1234", "Director"]], size=14)


@case("ticket_receipt_policy", "ticket_receipt_policy.pdf", TICKET, "name", "movie ticket with a name full of kind words", date=d(2026, 11, 8))
def _(p):
    simple_pdf(p, [["##Your tickets", "EXAMPLE MOVIE (UA) - Hindi, 2D", "Example Cinemas: Sample Mall", "Sat, 08 Nov 2026 | 9:45 PM",
                    "Screen 2   Seats: C5, C6   2 Tickets", "Booking ID: EXMV99887", "Total Rs. 480.00",
                    "Show this M-Ticket at the entrance. Cancellation policy: tickets once booked cannot be cancelled."]])


@case("upi_document3", "document (3).pdf", PAYMENT, "name", "UPI receipt with a meaningless name", date=d(2026, 10, 2))
def _(p): simple_pdf(p, [upi_lines()], size=14)


# ---- 6. hard cases: languages and layout
@case("hindi_mixed_ticket", "eticket_hi.pdf", TICKET, "layout", "Hindi-English mixed train ticket", date=d(2026, 12, 18))
def _(p):
    html_pdf(p, """<html><body style="font-family:FreeSans;font-size:15px;margin:40px">
    <h2>इलेक्ट्रॉनिक आरक्षण पर्ची / Electronic Reservation Slip</h2>
    <p>भारतीय रेल / Indian Railways</p>
    <p>पीएनआर / PNR: 4412345678 &nbsp; गाड़ी सं. / Train No: 12345 उदाहरण एक्सप्रेस</p>
    <p>यात्रा की तारीख / Date of Journey: 18-12-2026 &nbsp; प्रस्थान / Departure 06:15</p>
    <p>कोच / Coach: S4 &nbsp; बर्थ / Berth: 52 &nbsp; स्थिति / Status: CNF</p>
    <p>यात्री / Passenger: उदाहरण व्यक्ति (Example Person), 30, M</p>
    <p>कुल किराया / Total Fare: Rs. 455.00</p>
    <p>यात्रा के दौरान वैध फोटो पहचान पत्र साथ रखें। Carry a valid photo ID.</p></body></html>""")


@case("hindi_agreement", "kiraya.pdf", IMPORTANT, "layout", "rent agreement written in Hindi only")
def _(p):
    html_pdf(p, """<html><body style="font-family:FreeSans;font-size:16px;margin:50px;line-height:1.7">
    <h2>किरायानामा</h2>
    <p>यह किरायानामा आज दिनांक 01/04/2026 को उदाहरण नगर में मकान मालिक उदाहरण स्वामी, निवासी 1 नमूना मार्ग (जिसे आगे प्रथम पक्ष कहा गया है)
    तथा किरायेदार उदाहरण व्यक्ति, निवासी 2 नमूना गली (जिसे आगे द्वितीय पक्ष कहा गया है) के बीच किया गया।</p>
    <p>1. मासिक किराया 10,000 रुपये होगा, जो हर महीने की 5 तारीख तक देय होगा।</p>
    <p>2. जमानत राशि 20,000 रुपये होगी, जो मकान खाली करने पर लौटाई जाएगी।</p>
    <p>3. यह किरायानामा ग्यारह महीने के लिए मान्य है।</p>
    <p>4. किरायेदार मकान को किसी और को किराये पर नहीं देगा।</p>
    <p>प्रथम पक्ष के हस्ताक्षर ________ &nbsp; द्वितीय पक्ष के हस्ताक्षर ________</p>
    <p>गवाह 1 ________ &nbsp; गवाह 2 ________</p></body></html>""")


@case("small_text_statement", "e-stmt_1234.pdf", IMPORTANT, "layout", "bank statement in 5 pt text")
def _(p):
    rows = ["%02d/10/2026  UPI/EXAMPLE SHOP %04d/REF%06d          %s.00                %s.00" % (i + 1, 1000 + i, 123000 + i, 100 + i * 7, 50000 - i * 100) for i in range(40)]
    simple_pdf(p, [["#Example Bank - Statement of Account", "Account Number: XXXXXX1234   Period: 01/10/2026 - 31/10/2026",
                    "Opening Balance: 50,000.00", "Date        Narration                         Debit       Credit      Balance"] + rows +
                   ["Closing Balance: 46,000.00"]], size=5, leading=7)


@case("two_column_policy", "health_cover.pdf", IMPORTANT, "layout", "health policy schedule in two columns")
def _(p):
    c = canvas.Canvas(p, pagesize=A4)
    c.setFont("Helvetica-Bold", 18); c.drawString(50, 790, "Example Health Insurance - Policy Schedule")
    text_page(c, ["#Policy details", "Policy No: EXH-0000-1234", "Product: Example Family Health Plan", "Period of Insurance: 01/05/2026 to 30/04/2027",
                  "Sum Insured: Rs. 5,00,000", "Premium paid: Rs. 14,500.00", "#Intermediary", "Agent: Example Agent (code 1234)"],
              size=10, x=50, top=750, width=240)
    text_page(c, ["#Insured persons", "1. Example Person, 30, Self", "2. Example Spouse, 29, Spouse", "#Nominee", "Example Parent (Father)",
                  "#Cashless claims", "Show your health card at any network hospital.", "Claims helpline: 0000 000 0000"],
              size=10, x=310, top=750, width=240)
    c.showPage(); c.save()


@case("landscape_bp", "BP_EX456.pdf", TICKET, "layout", "landscape boarding pass", date=d(2026, 12, 20))
def _(p): simple_pdf(p, [flight_lines("20 Dec 2026")], pagesize=landscape(A4), size=13)


@case("cover_then_agreement", "Scanned_Docs_2026.pdf", IMPORTANT, "layout", "page 1 is a cover; the rent agreement is on page 2")
def _(p): simple_pdf(p, [["", "", "", "", "##Example Person", "##Papers 2026"], agreement_lines()], size=20)


# ---- 7. hard cases: dates
@case("ticket_future", "eticket_future.pdf", TICKET, "dates", "train ticket for 3 weeks ahead", date=d(2026, 12, 23))
def _(p): simple_pdf(p, [train_lines("23-Dec-2026", "28-Nov-2026")])


@case("ticket_past", "eticket_past.pdf", TICKET, "dates", "train ticket a month past", date=d(2026, 10, 30))
def _(p): simple_pdf(p, [train_lines("30-Oct-2026", "01-Oct-2026")])


@case("ticket_nodate", "eticket_nodate.pdf", TICKET, "dates", "train ticket with no date on it")
def _(p): simple_pdf(p, [[l for l in train_lines() if "Date" not in l]])


def dated_ticket(txt):
    return [["##Example Travels - e-Ticket", "PNR: EX12345   Booking ID: EXB4567", "Date of Journey: " + txt,
             "From: Sample City   To: Example Town   Departure 08:00", "Seat No: 14   Passenger: Example Person", "Total Fare Rs. 600.00"]]


@case("date_dmy_slash", "trip_a.pdf", TICKET, "dates", "date written 12/03/2026", date=d(2026, 3, 12))
def _(p): simple_pdf(p, dated_ticket("12/03/2026"))


@case("date_dmon", "trip_b.pdf", TICKET, "dates", "date written 12-Mar-2026", date=d(2026, 3, 12))
def _(p): simple_pdf(p, dated_ticket("12-Mar-2026"))


@case("date_iso", "trip_c.pdf", TICKET, "dates", "date written 2026-03-12", date=d(2026, 3, 12))
def _(p): simple_pdf(p, dated_ticket("2026-03-12"))


@case("date_us_long", "trip_d.pdf", TICKET, "dates", "date written March 12, 2026", date=d(2026, 3, 12))
def _(p): simple_pdf(p, dated_ticket("March 12, 2026"))


@case("irctc_insurance", "irctc_trip.pdf", TICKET, "dates", "IRCTC ticket with a travel-insurance block (policy no, premium, insured)", date=d(2026, 3, 12))
def _(p): simple_pdf(p, [train_lines(insurance=True)], size=10)


# ---- 7b. ID words that are not an ID: bookings, tickets and receipts that list the ID proofs accepted (placeholder data)
@case("hotel_voucher_id", "BookingVoucher-EX00001234567890.pdf", TICKET, "id-mention",
      "hotel booking voucher with 'Passport, Driving License, Govt. ID and Aadhaar are accepted as ID proof(s)'", date=d(2026, 5, 5))
def _(p):
    simple_pdf(p, [["Booking Id: EX00001234567890", "Booking Voucher                PNR: 0000123456",
                    "Hotel Confirmation Number : 0000123456", "", "Example Business Hotel", "1 Sample Road, Example City",
                    "", "1-Night Stay        Check-in                 Check-out", "                    Mon, 04 May 2026         Tue, 05 May 2026",
                    "2 Guests            Example Person (Primary Guest)", "Room Type: Deluxe Double", "",
                    "Paid Amount         INR 3,182        You saved INR 430", "",
                    "This booking is non-refundable. You will not get a refund if you cancel this booking.", "",
                    "Important information",
                    "* Passport, Driving License, Govt. ID and Aadhaar are accepted as ID proof(s). Local ids are not allowed.",
                    "* You can download the Advance Receipt from My Trips, if the payment for this booking has been done fully.",
                    "* GST invoice can be collected directly from the property."]], size=10)


@case("train_id_proof", "ERS_4412300000.pdf", TICKET, "id-mention",
      "train ticket with 'carry Aadhaar / PAN / Passport / Voter ID as proof of identity'", date=d(2026, 3, 12))
def _(p):
    simple_pdf(p, [train_lines() + ["", "Passengers must carry one of the following original ID proofs during the journey:",
                                    "Voter Identity Card, Passport, PAN Card, Driving Licence, Aadhaar card, photo identity card issued by Government."]], size=10)


@case("flight_photo_id", "eticket_EX9876.pdf", TICKET, "id-mention",
      "flight e-ticket: 'carry a valid government photo ID such as Aadhaar or Passport'", date=d(2026, 3, 12))
def _(p):
    simple_pdf(p, [flight_lines() + ["", "Please carry a valid government photo ID such as Aadhaar, Passport or Driving Licence.",
                                     "International travel: Passport with at least 6 months validity is mandatory."]], size=11)


@case("hotel_invoice_passport", "Invoice_HTL_0042.pdf", BILL, "id-mention",
      "hotel tax invoice listing the guest's nationality and passport number (foreign guest)", accept=[RECEIPT, TICKET, PAYMENT])
def _(p):
    simple_pdf(p, [["TAX INVOICE", "Example Residency Hotel   GSTIN: 00AAAAA0000A0Z0", "Invoice No: HTL-0042   Invoice Date: 10/09/2026",
                    "Bill To: Example Person", "Nationality: Exampleland   Passport No: X0000000", "Check-in: 08/09/2026   Check-out: 10/09/2026",
                    "Description                  Qty     Rate        Amount", "Room charges (2 nights)      2       2,500.00    5,000.00",
                    "CGST 6%                                          300.00", "SGST 6%                                          300.00",
                    "Total Amount Due                                 5,600.00", "Payment: Card   Amount paid 5,600.00"]], size=11)


@case("passport_fee_receipt", "fee_receipt_0021.pdf", PAYMENT, "id-mention",
      "payment receipt for a passport appointment fee (receipt, not the passport)", accept=[RECEIPT, BILL, IMPORTANT])
def _(p):
    simple_pdf(p, [["Payment Receipt", "Payment successful", "Paid to: Passport Seva fee (example)", "Transaction ID: 0000111122223333",
                    "Amount: Rs 1,500.00", "Date: 02/10/2026", "Application type: Fresh passport, normal", "UPI Ref: 000011112222"]], size=13)


@case("cab_receipt_id", "ride_receipt.pdf", RECEIPT, "id-mention",
      "ride receipt whose footer says 'drivers are verified with Aadhaar and driving licence'", accept=[PAYMENT, BILL])
def _(p):
    simple_pdf(p, [["Thanks for riding with Example Cabs", "Receipt   Trip ID: CAB000123", "Date: 20/10/2026",
                    "Base fare            Rs 120.00", "Distance (8.2 km)    Rs 98.40", "Time (22 min)        Rs 44.00", "Taxes                Rs 13.12",
                    "Total                Rs 275.52", "Paid by UPI   Transaction ID 0000999988887777", "",
                    "All drivers are verified with Aadhaar and Driving Licence."]], size=12)


@case("kyc_form_blank", "kyc_form.pdf", DOCUMENT, "id-mention",
      "blank KYC form asking for 'ID type: Aadhaar / Passport / Voter ID, ID number ____'", accept=[IMPORTANT])
def _(p):
    simple_pdf(p, [["Customer Information Form", "Name: ______________________", "ID type (tick one): Aadhaar / Passport / Voter ID / Driving Licence",
                    "ID number: ______________________", "Address: ______________________", "Signature: __________"]], size=13)


@case("aadhaar_letter", "aadhaar_letter.pdf", ID, "id-mention",
      "Aadhaar-style letter: 'Government of India', placeholder number, DOB, gender (still an ID)", accept=[IMPORTANT])
def _(p):
    simple_pdf(p, [["Government of India", "Unique Identification Authority of India", "Enrolment No: 0000/00000/00000",
                    "To: Example Person", "Your Aadhaar No.: 0000 0000 0000", "DOB: 01/01/1990", "MALE / Male",
                    "Aadhaar - Aam Aadmi ka Adhikar"]], size=14)


@case("passport_scan", "scan_p1.pdf", ID, "id-mention",
      "passport-style data page: 'Republic of India', nationality, date of birth (still an ID)", accept=[IMPORTANT])
def _(p):
    simple_pdf(p, [["REPUBLIC OF INDIA", "PASSPORT", "Type: P   Country Code: IND   Passport No.: X0000000", "Surname: PERSON",
                    "Given Name(s): EXAMPLE", "Nationality: INDIAN   Sex: M   Date of Birth: 01/01/1990", "Place of Birth: EXAMPLE CITY",
                    "Date of Issue: 01/01/2020   Date of Expiry: 31/12/2029"]], size=14)


# ---- 8. hard cases: broken files
def salary_pdf(p):
    for c in CASES:
        if c["id"] == "salary_slip":
            c["make"](p)


@case("pw_statement", "AccountStatement_Nov2026.pdf", IMPORTANT, "broken", "password-protected bank statement (name says statement)")
def _(p):
    tmp = p + ".src.pdf"; CASES_BY["bank_statement"]["make"](tmp); encrypt(tmp, p); os.remove(tmp)


@case("pw_salary", "doc_2211.pdf", IMPORTANT, "broken", "password-protected salary slip with a meaningless name")
def _(p):
    tmp = p + ".src.pdf"; salary_pdf(tmp); encrypt(tmp, p); os.remove(tmp)


def encrypt(src, dst):
    w = PdfWriter(clone_from=PdfReader(src))
    w.encrypt(user_password="1234", owner_password="5678", algorithm="AES-128")
    with open(dst, "wb") as f:
        w.write(f)


@case("truncated", "boarding_pass_trunc.pdf", TICKET, "broken", "boarding pass cut off at 60% of its bytes", date=d(2026, 3, 12))
def _(p):
    tmp = p + ".src.pdf"; simple_pdf(tmp, [flight_lines()])
    data = open(tmp, "rb").read(); os.remove(tmp)
    open(p, "wb").write(data[: int(len(data) * 0.6)])


@case("garbage", "Download_failed.pdf", DOCUMENT, "broken", "not a PDF at all (random bytes)")
def _(p): open(p, "wb").write(b"\x00\x01garbage" + os.urandom(3000))


@case("zero_pages", "empty_pages.pdf", DOCUMENT, "broken", "valid PDF with 0 pages")
def _(p):
    objs = [b"<< /Type /Catalog /Pages 2 0 R >>", b"<< /Type /Pages /Kids [] /Count 0 >>"]
    out = bytearray(b"%PDF-1.4\n"); offs = []
    for i, o in enumerate(objs, 1):
        offs.append(len(out)); out += b"%d 0 obj\n" % i + o + b"\nendobj\n"
    x = len(out)
    out += b"xref\n0 %d\n0000000000 65535 f \n" % (len(objs) + 1) + b"".join(b"%010d 00000 n \n" % o for o in offs)
    out += b"trailer\n<< /Size %d /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % (len(objs) + 1, x)
    open(p, "wb").write(bytes(out))


@case("zero_bytes", "ticket_0bytes.pdf", TICKET, "broken", "0-byte file named like a ticket (expected: whatever the name says)")
def _(p): open(p, "wb").close()


@case("many_pages", "course_reader_full.pdf", DOCUMENT, "broken", "300-page course reader")
def _(p): simple_pdf(p, [LECTURE] * 300)


CASES_BY = {c["id"]: c for c in CASES}


# ------------------------------------------------------------------ the expected plan
def expected_action(kind, date, age, area):
    """What the built-in rules should do with a PDF of this kind (BuiltInRules pdf_*, protect_important_pdf, old_download)."""
    if kind in (IMPORTANT, ID):
        return "KEEP"
    if kind == TICKET:
        if date is not None and (NOW_MS - date_ms(date)) / DAY_MS > 7:
            return "DELETE"
        if date is None and age > 180:
            return "DELETE"
    if kind in MONEY and age > 90:
        return "DELETE"
    if kind == OTP and age > 1:
        return "DELETE"
    if area == "download" and age > 180:                   # old_download (the test gives every file 2 MB)
        return "DELETE"
    return "KEEP"


def date_ms(dt):
    return int(datetime.datetime(dt.year, dt.month, dt.day, tzinfo=datetime.timezone.utc).timestamp() * 1000)


def main(out):
    pdir = os.path.join(out, "pdfs")
    os.makedirs(pdir, exist_ok=True)
    rows = []
    for c in CASES:
        path = os.path.join(pdir, c["name"])
        c["make"](path)
        acts = ",".join("%s:%d=%s" % (ar, ag, expected_action(c["kind"], c["date"], ag, ar)) for ar in AREAS for ag in AGES)
        rows.append("\t".join([c["id"], c["name"], c["kind"], ",".join(dict.fromkeys(c["accept"])),
                               c["date"].isoformat() if c["date"] else "-", c["group"], acts, c["note"]]))
        print("%-22s %-40s %s" % (c["id"], c["name"], c["kind"]))
    with open(os.path.join(out, "manifest.tsv"), "w", encoding="utf-8") as f:
        f.write("# now=%d\n" % NOW_MS)
        f.write("# id\tfile\tkind\taccept\tdate\tgroup\tactions(area:age=action)\tnote\n")
        f.write("\n".join(rows) + "\n")
    print(len(CASES), "PDFs in", pdir)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
