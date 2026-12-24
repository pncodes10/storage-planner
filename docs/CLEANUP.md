# Clean up: what really happens (2.2)

Only files you have **reviewed** are acted on, with the action you saw (`core/ReviewMarks`).

## One question (4.6)
The app asks once, for all files together, after the smaller copies are made and before anything moves (`CleanupRun.Ask`, on
the clean-up screen). It says how many files go, how much that is, and which stay and why. Only the files in the question go.
A no leaves every file where it is and in the plan. If you leave the screen, Home leads back to it.

The app can't count on Android asking: newer versions of Android's media component show no dialog for a trash request from an
app that has all-files access, as this one has; older versions still show theirs, after the app's question. An app can't tell
beforehand, so it always asks itself. Up to 4.6.1 the app relied on Android's dialog, and on newer phones photos and videos
went to the bin without one.

### From a notification
**Delete** in a daily notification (or a tap on it) opens the same screen with the same question, for that notification's files
only: other reviewed files don't go along. The files are shown with picture and reason, and there is a third answer, *Keep,
never suggest again*.
- What the notification showed counts as the review of its files, in this clean-up only. No mark, choice or day changes before a
  file is in the bin: after a no (here or to Android's own question), when a file can't be moved, or when the app is closed
  while the question waits, it is in the plan exactly as before. After a no those files come in no notification for a week.
- While an analysis runs nothing can move: the app offers to pause it, and asks its question once it has stopped.
- Before the question each file is looked at again (`NoticeTap`): still the same file, still suggested for the same reason,
  nothing in it to protect. Then comes the last check below.
- A file you set to delete later may be one the plan keeps. This clean-up treats it as if you had chosen "delete", so a copy
  still needs another copy that stays.

## The last check (4.6)
`core/BinCheck` looks at the phone, not at the plan: before the question below, again after your yes, and again right before
each request to Android and each file moved without one.
- **Unchanged:** the file is there with the size and date it was analysed with (two seconds apart is the same date).
- **A copy leaves a copy:** a file that goes because it is a copy needs another one that is on the phone, unchanged, and not
  part of the same clean-up: an identical file for an exact copy, the original for a sent copy, a better or other shot of the
  moment for a worse shot. This is worked out for the whole clean-up first, so the order does not matter. A copy you set to
  delete yourself needs any other copy of the group. A file that goes for a reason of its own (an old meme) needs none.
- **Installers:** one that goes because the app is installed stays if the app was removed meanwhile. An extra installer of an
  app you don't have needs the one that stays, on the phone and unchanged.
- **Made smaller:** the new copy is there, whole.

A file also needs to be reviewed still: when a rule edited meanwhile gives it another action or another reason, it stays.

What fails stays where it is, and in the plan. The summary says how many and why.

## Removing
Files to remove go to **Android's Recycle bin** (`TrashAction`). The app never deletes a file outright. Anything in the bin
can be put back for 30 days, from History (the file > Put back) or the Files app's bin.
- **Photos, videos and music**: Android's trash request (`MediaStore.createTrashRequest`). Each file is looked up in its own
  collection. In 2.2.0 the general "files" items made Android refuse the whole request, and nothing moved.
- **Other files** (documents, downloads, leftovers, installers) have no Android trash request. They are marked as trashed in
  Android's media index (`IS_TRASHED`). That is the same bin, with the same 30 days.
- A file Android does not list yet is scanned into its index first.

The APK audit allows the trash request and changes to the media index from `TrashAction` only. Delete and write
requests stay forbidden.

## Making smaller
1. A checked copy is made next to the original, named **`NAME_sp.ext`** (`sp` = Storage Planner): `IMG_2041.jpg` gives
   `IMG_2041_sp.heic` (or `.webp`), and `VID_7.mp4` gives `VID_7_sp.mp4`. It keeps the original's date. Photos use
   `ImageCompressor`; videos use `VideoCompressor` at level High. Slow-motion and high-speed videos (over 61 fps) are
   never suggested. Music is not made smaller yet.
2. A file that changed since the analysis (size or date) is left alone. So is a copy that fails its checks.
3. Once the copies are made, the originals go to the Recycle bin in the same request as the files to remove.

Copies are made in the background service (`AnalysisService`, action `CLEANUP`), one file at a time. You can stop
it between files. If you say no to the question, the copies stay, and the next clean-up uses them instead of making
them again.

## After
- The files it is done with leave the plan (`core/Settled`): removed, made smaller, kept by you, or never to be made smaller
  (`core/Lasting`: a Motion Photo, a picture that does not get smaller, music...). A reason that can pass, like too little free
  space, leaves the file in the plan.
- **Summary**: space freed, files removed, files made smaller, files you keep, and what was left alone and why.
- **See what changed**: every file of that clean-up. A file made smaller shows the original on the left and the new
  copy on the right.
- **History** (Clean up > More, or the summary): every clean-up, searchable by file name. A name copied from the
  Recycle bin (`.trashed-1712345678-IMG_2041.jpg`) works as it is. Files you kept are listed too. Tap a file to see what happened and why, and to
  open the new copy or the original in the bin.

History is kept in `history.tsv` in the app's private files (`HistoryStore`).

## PDFs (2.2, improved in 2.4)
`PdfCheck` decides what a PDF is from its name and its text. Page 1 is drawn with `PdfRenderer` and read by the same
text reader as photos:
- if page 1 gives fewer than 8 clear words, it is read again in greyscale (text on coloured boxes, as on ID cards);
- if it is still under 15, page 2 is read too (a cover page).

| Kind | Removed after |
|---|---|
| Ticket, boarding pass | 7 days after its date; 180 days old if it has no date |
| Receipt, payment, bill, invoice | 90 days |
| One-time code | 1 day |

**Never removed** (except an identical copy):
- **Important papers:** IDs, certificates, mark sheets, policies, agreements, medical reports, statements, pay slips and
  warranty cards.
- **Unread PDFs:** a PDF that cannot be opened (password, damage), or whose text cannot be made out (another script).
  Its name decides instead when it says what the PDF is.

**Names:** joined words are split, so `AccountStatement_Nov2026` reads as a statement. A weak name word (policy,
report, statement) does not beat a page that clearly reads as a ticket, payment or code.

**On the page:**
- A ticket's travel-insurance words don't make it a policy.
- A booking, ticket, receipt, payment or bill that only lists the ID proofs accepted is not an ID. For example, a hotel
  voucher saying "Passport, Driving License, Govt. ID and Aadhaar are accepted as ID proof(s)". On such a page the
  card's own fields must show: its number, "Government of India", gender or date of birth (2.5).
- Hotel bookings (booking voucher, check-in, check-out, hotel confirmation) count as bookings and go 7 days after
  their date. Dates like "March 12, 2026" are read.

Checked on 60 invented PDFs (`tools/pdf_corpus`, `PdfCorpusTest`, read by the app's own text reader):

| | before | after |
|---|---|---|
| right kind | 85% | 92% (95% by rule group) |
| right plan action | 92% | 98% |
| important papers removed | 6 | 0 |

## Large PDFs (2.6)
A large PDF is one of at least 10 MB. That size is the same for everyone and has no setting.

One size is in Settings › PDFs:
- **Skip PDFs smaller than** 100 KB (default). Smaller PDFs aren't drawn or read; their name alone decides. They free
  little space, and a whole scan saves the time of reading them.

What happens to a large PDF depends on what's in it. How much of it is pictures only says how it was made, not
whether it matters. So pictures decide shrinking, and content decides removing.

A PDF counts as reading material when either:
- two of its words appear on page 1, or on page 2 when page 1 has under 40 clear words (a cover). For example
  "table of contents", "ISBN", "user manual", "inside this issue", "editorial" or "subscribe";
- its name says so (magazine, brochure, catalogue, manual, guide, book…) and the page says nothing more specific.

| What it is | What the plan does |
|---|---|
| A scan: at least 85% of the file is pictures, at most 2 fonts (`PdfScan`) | **Made smaller** (any kind, important papers too) |
| Mostly pictures (95% or more) but with some text: a magazine, brochure or photo book (2.7) | **Made smaller**; the plan says its text can no longer be selected or searched |
| Book, manual, brochure, catalogue, magazine or course material | **Removed** after 30 days |
| Any other plain PDF in Download, chat documents or Telegram | **Removed** after 180 days, if nothing else applies |
| Important paper, ID, unreadable | Never removed; a scan of one is still made smaller |

**Making a scan smaller** (`tools/PdfShrinker`):
- Each page is drawn at 200 dpi (at most 3300 px), saved as JPEG quality 80, and written as a new PDF of the same
  page sizes (`tools/PdfWriter`).
- The copy is kept only if:
  - it has every page;
  - up to 6 pages spread over it look the same (SSIM at least 0.93 at 600 px);
  - it saves at least 30%.
- It's saved as `NAME_sp.pdf` next to the original, which goes to the Recycle bin as for other files made smaller.
- On a simulated 3-page 300 dpi phone scan, the copy went from 8.0 MB to 0.98 MB (88% smaller), at SSIM 0.98–0.99
  per page.
- The PDF Lab shows whether a picked PDF is a scan, and makes a test smaller copy of scans in
  `Download/StoragePlanner/compressed`.

**Still open:**
- Hindi text (kept as unread);
- a QR-only pass (judged a document);
- a damaged ticket (no date, so 180 days).
