# What "Analyse my storage" does, and how to make it faster

Review of version 3.2.0 (branch `claude/hello-paepj1`, commit `1c5b4e7`). Line numbers are for that commit. Paths are under `app/src/main/java/com/storageplanner/`.

**[V]** checked in the code or docs. **[M]** measured on a phone (from `docs/PERF-background-slowdown.md`). **[E]** estimate or opinion.

## Summary
- **Text is read before Mirage.** Each batch of 12 files, biggest first, runs its stages one after another: photo details, decode at 1024 (fingerprint, sharpness, ZXing codes, faces at 512, eyes), video metadata, PDFs, sorting, Tesseract (1600), SceneNet (448), Mirage (1600), then videos. The order is just the statement order in `Scanner.batch` and `Sorter.java:199-200`.
- **Mirage is about 56% of the time** (98 of 173.5 s, measured on the phone in 1.9.2). It is one locked engine and runs on every sorted picture, though only three built-in rules read its tags. Running it only where it can change the plan, and on its own thread alongside the next batch, are the two big wins (estimate: 30–50% and 15–30%).
- **"Try on my pictures" wipes the saved results.** The sample run saves its few pictures as the last results, so the next full analysis starts almost from scratch.
- **Redone on every scan, even for unchanged files:** full hashes of duplicates, video and music metadata, installer info, and the compression check. That check fully decodes up to 17 files (estimate 10–60 s) and never reuses its saved result.
- **The same picture is decoded 3–6 times.** For a 12 MP photo the 1024, 1280 and 1600 decodes all decode the same 2000x1500 picture, and text and Mirage repeat the identical 1600 decode. Burst photos get faces and eyes twice.
- **Threads:** new threads every batch, the scene decode runs under a lock, PDFs and videos use one thread, and the text reader is driven through the main thread. The progress-screen rebuild has a slow match: `det.blurry` is a list searched inside a nested loop.

## 1. The flow

### 1.1 From the button to the worker [V]
1. `SetupScreen.java:90-91` calls `startAnalysis()`, then `MainActivity.startAnalysis` (`:545-565`). That begins the analysis state, opens the progress screen, asks for notifications and (once) the battery exemption, and starts the foreground service `AnalysisService`. If Android refuses the service, a plain `analysis` thread runs instead.
2. `AnalysisService.java:75` starts one worker thread. `work()` raises its priority, takes a wake lock and calls `AnalysisRunner.run`.
3. `AnalysisRunner.run` (`:41-162`):
   - `Perf.apply` sets workers = min(4, cores), 6 text pictures in flight, and high priority (`Perf.java:32-37`).
   - It loads the last results into `opt.previous`, keyed by path (`:64-68`), then calls `Scanner.scan` (`:93`).
   - After the scan: `Calibrator` (`:113`, if not paused), `UnitBuilder` with the rules (`:117`), `ResultFiles.save` (`:123`).
   - Last, it posts `Session.loadKept` + `Session.set` (which builds the plan) to the main thread and waits up to 60 s (`:127-139`).

### 1.2 Inside `Scanner.scan` [V]

**Phase A, on one thread:**
1. Installed apps and their stats.
2. A walk over all storage (`:147-176`): `listFiles`, `isDirectory`, `length` and `lastModified` per file.
3. The sample or the Settings picture limits.
4. Magic-byte types for media, `.apk` and `.pdf` files (`:195-203`).
5. **Duplicates** (`:205-228`): group by size (files of 4 KB or more, caches and trash left out); quick hash (first and last 64 KiB plus the size) only within same-size groups; full SHA-256 only when quick hashes match. Size alone already rules out most files.
6. `apkInfo` for installers, and favourites (one MediaStore query).
7. The work list: pictures, videos, music, and PDFs of at least 100 KB (smaller PDFs are judged by name), ordered with files done last time first, then biggest first (`:289-300`).

**Phase B, `analyse()`:** batches of 12 (`:86`, `:333-368`). The stages of a batch run one after another (`:371-462`):

| # | Stage | What runs | Threads |
|---|---|---|---|
| B1 | Photo details | EXIF date, Motion Photo | analysis thread |
| B2 | Analysing photos | Camera and WhatsApp-sent photos: one 1024 decode gives fingerprint (pHash), sharpness and `Sorter.measure` (ImageSignals, ZXing plus a "try harder" pass on flat or paper pictures, faces at 512, eyes/smile/looking). Paper-like pictures are decoded again at 2048 (`Sorter.java:59-64`). Other pictures: size only | `Par`, up to 4 |
| B3 | Videos / music | `pf.video` (MediaMetadataRetriever + MediaExtractor), bitrate | analysis thread |
| B4 | PDFs | render page 1, OCR, OCR in grey if needed, page 2 + OCR if needed, `PdfScan` | analysis thread, waits for each OCR |
| B5 | Sorting | 1024 decode for pictures not measured in B2, then classify | `Par` |
| B6 | Text | Tesseract in a hidden WebView. Screenshots first, then newest. Decode 1600, encode JPEG q92; chat photos with no verdict are read again at 360 | 6 in flight; inside the WebView 1–3 workers |
| B7 | Scenes | SceneNet + Aesthetic on photo categories. Decode 448 **inside a lock** (`Sorter.java:339-343`) | 4 threads |
| B8 | Mirage | Every sorted picture not yet seen. Non-camera first. Decode 1600 | **one** engine (`MirageEngine.java:70`), 2 decode-ahead threads |
| B9 | Video checks | MP4 index; only suspicious videos decode 3 richest keyframes + middle frame at 1024, then faces; fingerprint for camera/sent pairs of the same length | analysis thread |

**After each batch:** camera photos taken within 10 minutes of a done photo move to the front. At most every 4 s, two things block the analysis thread:
- `qualities()` for complete burst groups: decode 1280, faces and eyes again, `PhotoQuality`.
- A checkpoint for the progress screen: a full `UnitBuilder` + `FinalPlan` + `Piles` (`AnalysisRunner.snapshot`), and a save of the whole results file every 60 s.

**Model order per picture:** EXIF → decode 1024 (pHash, sharpness, signals, ZXing, faces, eyes) → Tesseract → SceneNet → Mirage. Burst comparison comes later, at checkpoints. **Text is read before Mirage**, decided only by the statement order in `Scanner.batch` and `Sorter.java:199-200` (`scenes(...)` then `mirage(...)`). Because files go biggest first, the first batches are mostly videos.

### 1.3 Diagram
```mermaid
flowchart TD
  BTN["Tap: Analyse my storage<br/>SetupScreen:90"] --> MA["MainActivity.startAnalysis (main)"]
  MA --> SVC["AnalysisService: 1 'analysis' thread + wake lock"]
  SVC --> RUN["AnalysisRunner.run: load last results"]
  RUN --> A1["Apps + walk storage (3 stat calls per file)"]
  A1 --> A2["Magic bytes"]
  A2 --> A3{"Same size?"}
  A3 -- no --> A5
  A3 -- yes --> A4["Quick hash, then full SHA-256 on match<br/>(not cached across scans)"]
  A4 --> A5["apkInfo, favourites, work list biggest first"]
  A5 --> LOOP{"Next batch of 12"}
  subgraph BATCH["One batch, stages in turn"]
    B1["B1 EXIF + Motion Photo"] --> B2["B2 decode 1024: pHash, sharpness, signals,<br/>ZXing, faces, eyes; PAR x4"]
    B2 --> B3["B3 video/music metadata (every scan)"]
    B3 --> B4["B4 PDFs render + OCR, one at a time"]
    B4 --> B5["B5 sorting, decode 1024; PAR x4"]
    B5 --> B6["B6 Tesseract, decode 1600<br/>6 in flight, 1 WebView"]
    B6 --> B7["B7 SceneNet, decode 448 under lock; 4 threads"]
    B7 --> B8["B8 Mirage, decode 1600<br/>1 engine + 2 decoders"]
    B8 --> B9["B9 videos: index, then frames if suspicious"]
  end
  LOOP --> B1
  B9 --> CK{"4 s since checkpoint?"}
  CK -- yes --> Q["Burst quality: decode 1280, faces again; PAR"]
  Q --> SNAP["UnitBuilder + FinalPlan; save every 60 s"]
  SNAP --> LOOP
  CK -- no --> LOOP
  LOOP -- done or paused --> CAL["Calibrator: up to 17 full-size decodes and encodes"]
  CAL --> UB["UnitBuilder: rules"] --> SAVE["ResultFiles.save"] --> SES["Session.set + plan (main thread)"]
```

## 2. What runs in parallel [V]
- **One orchestrating thread** runs phase A and every stage of every batch.
- **`Par.forEach`** starts new threads on every call: min(workers, n), at most 4. Each call gets at most 12 pictures, often only 1–3, so threads often wait at the end of the stage.
- **Text:** a new 6-thread pool every batch (`Sorter.java:148,212`). All of it feeds **one WebView**, created on the main thread, and every read posts `evaluateJavascript` to the main thread (`OcrEngine.java:118-121`).
- **SceneNet:** 4 threads, but decoding is serialized under the lock.
- **Mirage:** one native engine behind `static synchronized`. Nothing else in the batch overlaps with it.
- **One thread only:** PDFs, video metadata and checks, EXIF, hashing, the walk, and the Calibrator.
- **Main thread:** OCR dispatch, `Session.set`/`loadKept` at the end, and UI updates (every 150 ms; the notification every 500 ms).
- **Checkpoints block the analysis thread.** `UnitBuilder` matches sent photos against camera photos in a nested loop, calling `det.blurry.contains` on an ArrayList inside it (`UnitBuilder.java:26,117-125`).

## 3. Duplicate and wasted work

### 3.1 Decodes [V]
Each `argb()` call opens the file three times: size, decode, and EXIF for the rotation (`AndroidPlatform.java:263-345`).
- A camera photo in a burst is decoded at 1024, 1280, 448 and 1600, plus 2048 if it looks like paper.
- A chat or screenshot image: size read, then 1024, 1600 (text), **1600 again** (Mirage), 360 (greeting) and 448 (scene, if it is a photo).

**[E]** For a 4000x3000 JPEG, 1024, 1280 and 1600 all use inSampleSize 2 (`:322`), so they decode the same 2000x1500 picture each time.

### 3.2 Models that run twice [V]
- Burst photos get faces and eyes in B2 and again in `Scanner.quality`.
- Mirage also asks for the text section (`Mirage.java:17`), so text is read twice. The Mirage README says its time is the same whichever sections are asked for.
- SceneNet and Mirage's scene overlap.

### 3.3 Not reused across scans [V]
The cache key is (path, size, mtime, type) (`Scanner.same:540`), plus a version for each stage. Redone every scan even for unchanged files:
- full SHA-256 and quick hashes, even though sha256 is saved (`ResultStore.java:95,214`);
- the magic-byte type;
- `pf.video` and the music bitrate (`:418-422`);
- `apkInfo`;
- the **Calibrator**: up to 17 full-size decodes (`Calibrator.java:78`), a quality search, and full WebP encodes (`:94`) after every finished analysis.

What clears the cache:
- A moved or renamed file is redone, because the key is the path.
- "Throw it away" deletes the saved results.
- **"Try on my pictures" overwrites the cache.** A sample run starts with no previous results (`AnalysisRunner:64`) but still saves its few pictures as *the* last results (`:123`, one file name in `ResultFiles.java:22`).
- The Settings picture limits remove files from the saved results.

### 3.4 Work the plan may not use
- [V] Mirage runs on every sorted picture (`Sorter.java:224`). Only three built-in rules read its tags: `accidental_shot`, `old_reference_photo` and `protect_people_mirage` (`BuiltInRules.java:100-104,135-136`). `v3Category` is only a tag for users' own rules.
- [V] Exact duplicates are known before the deep analysis, but every copy is still analysed in full.
- [V] The default minimum picture size is 0 (`PlanStore.java:225`), so stickers get Tesseract and Mirage. They come last (biggest first).
- [V] Dead code: `Sorter.sort(..Result..)` (`:82`) and `VideoCheck.run` (`:275`) have no callers. The per-stage time budgets now reset every batch (`Sorter.java:144,153`), so they limit nothing.

### 3.5 Videos [V]
- Normal videos decode no frames.
- Suspicious videos decode 4 full-size frames with `getFrameAtTime(CLOSEST_SYNC)`, scaled down afterwards.
- The fingerprint is skipped when its frame is already there, so no frame is decoded twice.
- One video file is still opened 3–4 times (metadata, index, frames).

## 4. Cost per stage
**[M]** Samsung S23 FE, 100 pictures, version 1.9.2, app in front: **173.5 s in total**. This was before the batch design, so the split may have changed.

| Stage | Seconds |
|---|---|
| Mirage | 98 (about 56%, about 1 s a picture) |
| Text reading | 43 (about 25%) |
| Analysing photos | 9 |
| Comparing similar photos | 3 |
| Sorting | 3 |
| Scenes (1.9.1) | 4.2 |

With the app in the background the same run took 976–1,050 s.

Other figures, not measured on a phone: video index 10–50 ms, suspicious video 0.5–1 s (from the docs; these look like design figures); faces about 0.2 s and SceneNet about 50 ms per picture (desktop, README); Mirage 1.4–2.2 s per picture (desktop).

**[E]** A 12 MP decode at inSampleSize 2 takes 40–90 ms, a full decode 120–250 ms; the Calibrator takes 10–60 s; re-hashing duplicates costs about 1–2 s per GB on every scan.

To confirm on 3.2.0, rerun the 100-picture test and read the app's "Timing" line (Lab log).

## 5. Improvements, ranked (all gains are [E])

| # | Change | Where | Effect | Effort / risk |
|---|---|---|---|---|
| 1 | Run Mirage only where it can change the outcome: accidental shots, old photos with no faces, pictures a delete rule would otherwise match. Run it on everything only if a user rule reads Mirage tags. Never skip it before deleting a picture. | `Sorter.mirageWorthy`, `RuleSet.Compiled` | 30–50% of a first scan | Medium; the risk is a missed people protection |
| 2 | Save sample results separately, or merge them into the last results. | `AnalysisRunner:64,123`, `ResultFiles` | Repeat analyses stay cached | Low |
| 3 | Give Mirage its own thread fed by a queue; the next batch goes on meanwhile. A file stays pending until its Mirage result is in. | `Sorter.mirage`, `Scanner.analyse` | 15–30% less wall time | Medium; pause and save handling |
| 4 | Decode once at 1600, then shrink in memory for 1024, 448 and 360. Read EXIF once. Reuse the 1280 burst decode. | `AndroidPlatform.argb`, `Scanner.batch`, `Sorter` | 2–4 fewer decodes per picture, about 5–10% of CPU | Medium; memory (about 8 MB per picture); recheck thresholds with `RulesEquivalenceTest` |
| 5 | Cache sha256, video/music metadata, `apkInfo`, and the type when size and mtime match. | `Scanner.scan:195-236,418-422` | Seconds to minutes; faster "Carry on" | Low |
| 6 | Reuse the Calibrator's saved estimates when its sample files are unchanged; crop with `BitmapRegionDecoder`. | `Calibrator`, `AnalysisRunner:113` | 10–60 s less per analysis; less out-of-memory risk | Low |
| 7 | Analyse one copy of each exact duplicate, copy the pixel results to the others, and classify each copy for its own folder. | `Scanner.batch` | Skips the analysis of every duplicate copy | Low–medium |
| 8 | Persistent thread pools; bigger picture batches; scene decoding outside the lock. | `Par`, `Sorter.textPool/scenes`, `Options.batch` | 5–10% | Low |
| 9 | `det.blurry` as a HashSet; sent-photo matching by aspect-ratio bucket; save less often. | `UnitBuilder:26,117-125`, `AnalysisRunner.SAVE_EVERY_MS` | Removes a slow spot at checkpoints | Low |
| 10 | Videos on 2 threads; `getScaledFrameAtTime`. | `Scanner.batch`, `AndroidPlatform.videoFrames` | Video batches 1.5–2x faster | Low–medium |
| 11 | Cheaper input to the text reader (grey or PNG, no main-thread hop); PDF OCR pipelined with picture OCR. | `readText`, `OcrEngine`, `PdfCheck.read` | Mostly helps in the background | Medium |
| 12 | Default minimum picture size of 30–50 KB, or cheap checks only for tiny files. | `PlanStore`, `Scanner.batch` | Faster end of a full run | Low |
| 13 | Order by expected saving per second (chat images, screenshots and suspicious videos before large camera photos). | `Scanner.order` | Better plans sooner when paused; same total | Low |
| 14 | Analyse while charging and idle (WorkManager). | new worker | Close to instant for repeat users | Medium |
| 15 | Use Mirage's text to skip Tesseract. | `Sorter`, `AlgorithmV3` | Up to the 25% spent on text | High; changes the categories rules rely on; only after a Lab comparison |
| 16 | Remove the dead code and the per-batch budgets. | `Sorter`, `VideoCheck`, `Scanner.Options` | Clarity only | Low |

**Suggested order:**
1. Items 2, 5, 6 and 9: cheap and safe.
2. Items 1 and 3: the big gains, on the stage that takes most of the time.
3. Items 4, 7 and 8.
4. After each step, run the same 100-picture test, read the app's "Timing" line, and check the plan comes out the same.
