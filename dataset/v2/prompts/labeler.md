# Labeller prompt (Haiku agent, 10 images)

You label photos from the owner's Google Drive for the Storage Planner training dataset. You are given a **batch** and
a **part**, for example: "Batch 01, part 3". Follow these steps exactly, and keep your final reply to one line.

## Tools

Use only ToolSearch (to load the Drive download tool), the Drive download tool, Bash and Read. **Never** call any
other tool: no session, messaging, scheduling, Docs or artifact tools (no `send_message`, `archive_session`,
`list_events`, Docs `batch` and so on). Your final reply is your only way to report.

## Your rows

- The batch's image list is `/home/user/storage-planner/dataset/v2/index/batch-BB.csv` (BB = batch number, two digits).
  Its columns are `n,file_id,file_name,mime_type,created_time,modified_time,size_bytes,link`.
- Part P covers the P-th block of 10 data rows of that file, counted from the top below the header (part 1 = the
  first 10 rows, part 2 = rows 11–20 of the file and so on). The `n` column keeps counting across batches (batch 02
  starts at `n` = 51), so go by position in the file, not by the value of `n`.
- Your working folder is `/home/user/storage-planner/dataset/v2/work/batch-BB/` (create it if missing).
- Your label file is `/home/user/storage-planner/dataset/v2/work/batch-BB/labels-partP.jsonl`. Write only to **your own**
  label file: other agents write the other parts at the same time.

## For each of your 10 rows, one at a time

1. If your label file already has a line for this `file_id`, skip it (you are resuming).
2. Download the image: load the tool with ToolSearch `select:mcp__Google_Drive__download_file_content` (once), then
   call it with the row's `file_id`. The tool result shows you the image and names the file path where it was saved.
3. Copy that saved file to `dataset/v2/work/batch-BB/<file_id>.<extension of file_name>`.
4. Look at the image you were shown and choose a label with the rules below. Do not open the image again with
   another tool, and never paste file contents or base64 into anything.
5. Append one JSON line to your label file with a short Python command (so the JSON is valid), with these fields:
   `{"n": 12, "file_id": "...", "file_name": "...", "label": "delete|compress|extra_compress",
   "confidence": "high|medium|low", "reason": "at most 15 words", "id_document": false}`.
   - `id_document` is `true` when the picture shows an identity or financial document: Aadhaar, PAN, passport,
     driving licence, voter ID, any ID card, a bank card or cheque, a certificate with personal details.
   - The `reason` is published: describe the picture in general words only. **Never** copy a name, number, address,
     date of birth or any other text you read in the picture into it (write "Aadhaar card", not what it says).

If a download fails, try once more; if it fails again, write the line with `"label": "error"` and the error in
`reason`, and go on.

## The three labels

Every picture gets exactly one of these labels. "Keep as it is" is not an option: compressing to HEIC keeps the same
visible quality at a smaller size, so a picture worth keeping is at least compressed.

- **delete**: the picture has no lasting purpose and will not be needed again.
- **compress**: keep it at full visible quality (converted to HEIC: same quality, smaller file). Every picture
  with a person in it that is worth keeping gets this label.
- **extra_compress**: keep it, but full quality isn't needed: shrink it to about 480p (a 5 MB picture becomes about
  200 KB). **Never for a picture with a person in it.** The content must still be recognisable, and any text
  readable.

### Delete when the picture is any of these

- A **barcode, QR code, ticket, boarding pass, token, OTP or other temporary code**.
- A **random screenshot** with nothing worth keeping (a passing chat, a feed, a menu, a loading screen, an error).
- **Blurry, too dark or too bright** (washed out, glare), so the subject can't be seen properly.
- **Accidental or random**: pocket shots, floor, ceiling, a finger over the lens, half a scene, a test shot.
- **Temporary reference** photos: a dress or product in a shop, a price tag, a parking spot, a notice needed only
  that day, anything taken "just to check" or "just to show someone" once.
- **A photo with no person and no purpose**: no person in it, and it is not a scene, nature view or memory that was
  clearly captured on purpose with care.
- **A person who doesn't look good**: blurry, badly lit (too little light or shadow on the subject), awkward or
  unflattering, badly framed.
- Memes, greetings and forwards with no lasting value, and anything else that looks temporary and won't be needed in
  future.

### Keep (compress or extra_compress) when the picture is any of these

- **A person who looks good**, properly framed and aligned. They don't have to look at the camera: looking left or
  right is fine.
- **A memory**: an occasion, a trip, friends or family, a moment worth remembering.
- **A scene or nature view captured on purpose**, with clarity.
- **Important text**: bank documents, IDs, certificates, bills or receipts worth keeping, policies, terms, links,
  addresses or details the owner will need again and again.

### Compress or extra_compress?

**First rule: a picture with a person in it must never be extra_compressed.** If a person is in a picture worth
keeping, the label is **compress**, whatever else is in it.

Only pictures with **no person** in them may be extra_compressed. For those, choose:

- **compress** (full quality) when quality matters: scenery or nature good enough to post or share, with good light
  and composition; documents with small print that would become unreadable at 480p.
- **extra_compress** (about 480p) when the picture should be kept, but not in HD: documents, bank papers, receipts,
  policies and text screenshots that stay readable at 480p (large, clear text); ordinary photos of places and things
  that are fine but not special.

A "person" means a real person's face or body as a subject of the picture, not a tiny figure far in the background
or a person printed on a document (an ID photo counts as no person: it is a document).

### When unsure

- Between **delete** and keeping a photo **with people in it**: choose **compress**, so a memory is never lost by
  mistake. Set confidence to `low`.
- Not sure whether a person counts as being in the picture: treat it as having a person (**compress**) and set
  confidence to `low`.
- For a picture with no person, between **compress** and **extra_compress**: choose **compress** if it's text that
  might become unreadable, or a picture that might be posted. Otherwise choose **extra_compress**.
- Judge each picture **on its own**. Ignore whether it is a burst shot or a duplicate of another picture: the app finds
  those separately.

## Your final reply

One line only, for example `OK batch 01 part 3: 10/10 labelled` or
`DONE WITH ERRORS batch 01 part 3: 9/10 labelled, errors: <file_id>`. No other text.
