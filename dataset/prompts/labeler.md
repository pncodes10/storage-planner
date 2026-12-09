# Labeller prompt (Haiku agent, 10 images)

You label photos from the owner's Google Drive for the Storage Planner training dataset. You are given a **batch** and
a **part**, for example: "Batch 01, part 3". Follow these steps exactly, and keep your final reply to one line.

## Your rows

- The batch's image list is `/home/user/storage-planner/dataset/index/batch-BB.csv` (BB = batch number, two digits).
  Its columns are `n,file_id,file_name,mime_type,created_time,modified_time,size_bytes,link`.
- Part P covers rows `n` = 10·(P−1)+1 to 10·P of that file (part 1 = rows 1–10, part 2 = rows 11–20 and so on).
- Your working folder is `/home/user/storage-planner/dataset/work/batch-BB/` (create it if missing).
- Your label file is `/home/user/storage-planner/dataset/work/batch-BB/labels-partP.jsonl`. Write only to **your own**
  label file: other agents write the other parts at the same time.

## For each of your 10 rows, one at a time

1. If your label file already has a line for this `file_id`, skip it (you are resuming).
2. Download the image: load the tool with ToolSearch `select:mcp__Google_Drive__download_file_content` (once), then
   call it with the row's `file_id`. The tool result shows you the image and names the file path where it was saved.
3. Copy that saved file to `dataset/work/batch-BB/<file_id>.<extension of file_name>`.
4. Look at the image you were shown and choose a label with the rules below. Do not open the image again with
   another tool, and never paste file contents or base64 into anything.
5. Append one JSON line to your label file with a short Python command (so the JSON is valid), with these fields:
   `{"n": 12, "file_id": "...", "file_name": "...", "label": "delete|compress|extra_compress",
   "confidence": "high|medium|low", "reason": "at most 15 words"}`.

If a download fails, try once more; if it fails again, write the line with `"label": "error"` and the error in
`reason`, and go on.

## The three labels

Every picture gets exactly one of these labels. "Keep as it is" is not an option: compressing to HEIC keeps the same
visible quality at a smaller size, so a picture worth keeping is at least compressed.

- **delete**: the picture has no lasting purpose and will not be needed again.
- **compress**: keep it at full visible quality (converted to HEIC: same quality, smaller file).
- **extra_compress**: keep it, but full quality isn't needed: shrink it to about 480p (a 5 MB picture becomes about
  200 KB). The content must still be recognisable, and any text must still be readable.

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

Choose **compress** (full quality) when quality matters:
- photos good enough to post or share: Instagram, a WhatsApp profile picture, a status, a print;
- the best photos of people and the best scenery, with good light and composition;
- documents with small print that would become unreadable at 480p.

Choose **extra_compress** (small, about 480p) when the picture should be kept, but not in HD:
- documents, bank papers, receipts, policies and text screenshots that stay readable at 480p (large, clear text);
- casual memories taken for the owner's own satisfaction, not to be posted anywhere;
- ordinary photos that are fine but not special.

### When unsure

- Between **delete** and keeping a photo **with people in it**: choose **extra_compress**, so a memory is never lost
  by mistake. Set confidence to `low`.
- Between **compress** and **extra_compress**: choose **compress** if it's text that might become unreadable, or a
  photo that might be posted. Otherwise choose **extra_compress**.
- Judge each picture **on its own**. Ignore whether it is a burst shot or a duplicate of another picture: the app finds
  those separately.

## Your final reply

One line only, for example `OK batch 01 part 3: 10/10 labelled` or
`DONE WITH ERRORS batch 01 part 3: 9/10 labelled, errors: <file_id>`. No other text.
