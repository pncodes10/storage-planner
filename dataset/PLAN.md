# Plan: a labelled image dataset for the Storage Planner model

**Status:** draft for the owner's review. Nothing runs until the owner says "start".

## 1. Goal

A dataset of the owner's real pictures from Google Drive, each with:
- a **label**: `delete`, `compress` or `extra_compress`, decided by an AI agent looking at the picture with the owner's
  rules (`dataset/prompts/labeler.md`);
- the **tags** that the app's storage analysis computes for the same picture (blur, brightness, faces, aesthetic,
  scene, text, barcodes, Mirage...), exactly as the phone would.

The first target is **500 pictures** (10 batches of 50). The index lists **1,000**, so the run can go on to 1,000 if
time and budget allow.

### The labels

| Label | Meaning |
|---|---|
| `delete` | no lasting purpose; won't be needed again |
| `compress` | keep at full visible quality (HEIC: same quality, smaller file) |
| `extra_compress` | keep, but small is enough (about 480p; a 5 MB picture becomes about 200 KB); **never for a picture with a person in it** |

"Keep as it is" is not a label: compressing to HEIC keeps the same quality at a smaller size. The full rules are in
`dataset/prompts/labeler.md`.

Note: the app's trained model (`core/TasteModel`, `tools/learner-lab/train_model.py`) knows keep / compress / delete
today. Training it on these labels will need `extra_compress` added to the trainer and the app; that is a later step,
not part of this run.

## 2. Folders and files (branch `create-dataset`)

| Path | What | Written by |
|---|---|---|
| `dataset/PLAN.md` | this plan | |
| `dataset/prompts/labeler.md` | the Haiku labeller's instructions | |
| `dataset/index/images.xlsx` | the 1,000 pictures, one tab per batch of 50 (`01` = 1–50, `02` = 51–100...) | index agent |
| `dataset/index/batch-BB.csv` | the same rows per batch, as CSV (agents read these) | index agent |
| `dataset/batches/batch-BB.xlsx` + `.csv` | the finished batch: link, label, tags, one column per tag | batch script |
| `dataset/progress.json` | which batches are done; the run resumes from here | batch script |
| `tools/dataset/` | the batch script and the desktop tagger | built in step 0 |
| `dataset/work/` | downloaded images and label files while a batch runs; **never committed** (in `.gitignore`), deleted after each batch | labellers |

### Columns of a finished batch

1. `image_link`: the Drive link to the picture.
2. `label`: delete / compress / extra_compress.
3. `tags`: all tags as one list (`id=value`, the same form as the app's "Train the model" CSV export).
4. `reason`, `confidence`: from the labeller (up to 15 words; high / medium / low).
5. `file_name`, `file_id`, `place`, `size_kb`, `rules_action`, `rules_reason`: what the app's rules suggest today.
6. Then **one column per tag**: `blur`, `brightness`, `dark_share`, `glare_share`, `aesthetic`, `faces`, `eyes_open`,
   `smiling`, `looking_at_camera`, `has_code`, `code_type`, `scene`, `category`, `text_amount`, `looks_like_page`,
   `id_document`, `screenshot`, `mirage_sees`, `mirage_people`, `mirage_scene`... (every tag the analysis produces).

## 3. Who does what

Sub-agents cannot start their own sub-agents (checked: a sub-agent has no agent tool). So the main session starts
every agent, and each agent replies with one line.

| Role | Model | Does | Replies |
|---|---|---|---|
| Orchestrator | main session (Opus) | starts agents, runs the batch script, keeps `progress.json`, wakes hourly | |
| Index agent (once) | Haiku | lists the Drive pictures, writes `dataset/index/` | `1000 indexed, 20 batches` |
| Labeller (5 per batch) | Haiku | 10 pictures each: download, label, append to its own label file | `OK batch 01 part 3: 10/10 labelled` |
| Batch script | plain code, no AI | analysis, merge, Excel sheet, commit and push | `PASS batch 01: 50/50` |

The batch script replaces the Sonnet worker: its job is mechanical, so running it as code saves one agent start-up per
batch. A Sonnet agent is started only when a batch fails in a way the script can't fix.

## 4. Steps

### Step 0: build and check the tools (before the night run) — done 9 Dec 2026

**How to run the analysis** (the app's storage algorithm on desktop): see
[`tools/dataset/README.md`](../tools/dataset/README.md). In short: `tools/dataset/setup.sh` once, then
`tools/dataset/analyze.sh <work folder> <batch csv>` writes each picture's tags and the rules' suggestion to
`tags.jsonl`; `tools/dataset/run_batch.sh BB` runs it as part of a whole batch.

Built and checked on 5 real pictures from Drive (1 camera photo, 4 WhatsApp group photos): download, prep (Mirage
about 1.5 s a picture, text reader), tagger (52–53 tags each), a Haiku labeller with this prompt, and the batch Excel.
Tags and labels agreed: the group photos were tagged people with 4–16 faces (rules: compress; Haiku: compress), the
photo of a handwritten note on a screen was tagged a reference photo (rules: delete; Haiku: delete). How it is built:
- `tools/dataset/setup.sh`: venv in `build/dataset/` (cactus-compute 4.2.6, Pillow + pillow-heif, Playwright 1.63.0
  to match the installed Chromium, openpyxl), the pinned Mirage model (sha256 checked), and the Java classes.
- `tools/dataset/prep.py`: per picture, the upright picture (EXIF rotation applied, HEIC decoded), its size, Mirage's
  answer and the text reader's words, as sidecars in the work folder.
- `tools/dataset/Tagger.java`: a virtual phone (folders guessed from the file names) scanned with the app's own
  `Scanner`, `UnitBuilder`, `FinalPlan`, `Tags` and `Learner.features`; the desktop platform reads the sidecars.
  (`JvmPlatform` is no longer `final`, so the tagger can extend it.)
- `tools/dataset/analyze.sh`: prep, then the tagger, on one batch: the analysis on its own.
- `tools/dataset/make_batch.py` and `run_batch.sh BB [--no-commit]`: as below; exit 2 when labels are missing.

The original plan for this step:


1. **Desktop tagger** (`tools/dataset/`, plus a Java program in `jvmtest/`): runs the app's own code (`Scanner`,
   `UnitBuilder`, `Tags.of`, `Learner.features`) on a folder of pictures:
   - faces (YuNet), the scene network, blur, brightness, barcodes and the other measurements: the app's Java code,
     on desktop Java;
   - text: the app's Tesseract page run in Chromium (`tools/test_ocr_page.py`), saved next to each picture;
   - Mirage: the `cactus-compute` 4.2.6 Python package with the app's pinned model (checked on 9 Dec 2026:
     about 1.3 s per picture at the phone's 1600 px, and `core/Mirage.java` reads its answer), saved next to each
     picture;
   - **place** (camera / screenshots / WhatsApp / downloads) guessed from the file name, because Drive has no phone
     folders: `IMG-…-WA…` = WhatsApp, `Screenshot_…` = screenshots, `IMG_…`/`PXL_…` = camera, the rest = other;
   - **age** from the photo's own date (EXIF), else the Drive dates; "now" fixed to the day of the run.
2. **Batch script** (`tools/dataset/run_batch.sh BB`): checks there are exactly 50 labels with no gaps or repeats, runs
   the tagger, writes `batch-BB.xlsx` and `.csv`, updates `progress.json`, commits "Dataset batch BB (rows a–b)",
   pushes, deletes `dataset/work/batch-BB/`, prints one line.
3. **Check**: run both on 5 real pictures; compare a few tags with what the phone's Algorithm Lab shows.

The tools live in `tools/` and `jvmtest/`, not `app/`, so the app doesn't change and no release is needed.

### Step 1: the index (once) — done 9 Dec 2026

Drive listing: 38,084 pictures (36,561 JPEG, 1,523 PNG) in 381 pages; 12,331 after dropping repeated copies (about
5,000 pictures are in Drive 6 times). 1,000 picked at random (seed in `progress.json`): 880 other, 119 WhatsApp,
1 screenshot. Most camera photos are named like `20260726_135538.jpg`, which the file-name guess counts as "other".


The pictures are picked **at random** from the whole Drive, not the first or newest 1,000 in a row, so the dataset
covers every year, trip and kind of picture rather than one stretch of days.

1. One Haiku agent ([`dataset/prompts/indexer.md`](prompts/indexer.md)) lists **every** picture (JPEG, PNG, WebP,
   HEIC) the owner has in Drive, page by page, with metadata only (no downloads), into `dataset/index/all-images.csv` (`file_id,file_name,mime_type,created_time,
   modified_time,size_bytes,link`). It saves after every page, so a cut-off listing resumes from where it stopped.
2. A script ([`tools/dataset/make_index.py`](../tools/dataset/make_index.py)), not the agent, does the random pick, because a language model can't
   shuffle reliably:
   - it shuffles the full list with a fixed seed written in `progress.json`, so the same seed always gives the same
     pick and a resumed run doesn't pick different pictures;
   - it takes the first 1,000 of the shuffled list (or all of them, if Drive has fewer);
   - it drops bursts and duplicates by name and size before picking (the app handles those);
   - it keeps the random order inside the batches, only checking that each batch of 50 has a mix of places
     (camera, WhatsApp, screenshots, other) in about the same share as the whole Drive.
3. It writes `dataset/index/images.xlsx` (20 tabs of 50) and `batch-01.csv` … `batch-20.csv`, and commits them.

### Step 2: the batch loop (batch BB = 01, 02, …) — 1,000 labelled 10 Dec 2026

All 20 batches done: 670 delete, 316 compress, 14 extra_compress; 225 low confidence;
every row tagged. The report is in `progress.json` ("report").

**v2 (10 Dec 2026), `dataset/v2/`:** a second set of 1,000 from the shared Drive folder "Photos dataset" (a more
typical phone mix: WhatsApp, camera, screenshots). Same tools with `DS=dataset/v2`; ID documents have their file
name and reason removed before publishing (`redact_id_documents` in `dataset/v2/progress.json`). All 20 batches
done: 600 compress, 309 delete, 91 extra_compress; 77 low confidence; every row tagged; 23 rows redacted. The
report is in `dataset/v2/progress.json` ("report").

1. The orchestrator starts 5 labellers at the same time, each with one line:
   `Follow /home/user/storage-planner/dataset/prompts/labeler.md. Batch BB, part P.` (P = 1…5).
2. Each labeller downloads its 10 pictures into `dataset/work/batch-BB/` (named by Drive file ID, so no two agents
   write the same file), labels them, and writes only its own `labels-partP.jsonl`. It replies with one line.
3. When all 5 have replied, the orchestrator runs `tools/dataset/run_batch.sh BB`, which prints `PASS …` or what is
   missing.
4. If pictures are missing a label, the orchestrator starts one labeller for just those pictures, then runs the script
   again.
5. Next batch.

Only the batch script writes the Excel sheet and commits, once per batch, so files are never written by two agents at
the same time.

## 5. Tokens: why 10 pictures per labeller

A picture shown to an agent stays in its context, and every later step of that agent reads the whole context again.
Estimates, from the test run on 9 Dec 2026 (about 16k tokens of fixed context per agent step, about 2k per picture,
two steps per picture):

| Labelling 50 pictures | Agent steps | Context at the end | Input tokens read (most from cache) |
|---|---|---|---|
| one agent for all 50 | ~100 | ~120k | ~7–8 M |
| 5 agents × 10 (this plan) | 5 × ~21 | ~40k | ~3 M |

So 10 per agent reads about 2.5 times fewer tokens than 50 per agent. Going smaller (5 per agent) would save only a
little more, because each new agent starts with the same fixed context.

Other savings:
- each picture is seen once, when it is downloaded;
- the orchestrator gets about 6 one-line replies per batch;
- the analysis and the Excel sheets are plain code.

## 6. Running overnight, and resuming

- **Hourly reminder**: a scheduled task wakes the main session every hour with: "Dataset run check-in: pull
  `create-dataset`, read `dataset/progress.json`; if no agents are running, resume from the first unfinished batch;
  when the target is reached, delete this scheduled task and report."
- **Everything needed to resume is in the repo**: the index, the finished batches and `progress.json`. If the session
  runs out of usage or the container is replaced, the next check-in pulls the branch, rebuilds the tools (about a
  minute: Java, the Python Mirage package, the model) and redoes at most one unfinished batch. Labellers skip pictures
  already in their label file.
- **The run stops** at the target (500, or 1,000 if chosen), and the scheduled task deletes itself.
- **In the morning**: a short report in `dataset/progress.json` and in chat: batches done, labels per class,
  low-confidence count, any errors.

## 7. Decisions for the owner before "start"

**Answered 9 Dec 2026:** commit the dataset to the public repository; index 1,000 and label 500 tonight; no owner
pilot (the orchestrator checks batch 01 itself); Haiku labellers; the whole Drive, file names included.

1. **Privacy: the repository is public.** Image links, file names and tags (for example `id_document=yes`, text
   amounts, people counts) would be visible to anyone; the pictures themselves are never committed, and Drive links
   open only for the owner. Choose one:
   - make the repository private (GitHub: Settings → General → Danger zone → Change visibility); or
   - put the dataset in a separate new private repository; or
   - accept it as public.
2. **Which pictures**: the whole Drive, or particular folders? And should file names be in the sheet?
3. **Target**: 500 tonight (index 1,000), or go on to 1,000?
4. **Pilot**: run batch 01 first and let the owner (or a Sonnet agent) check some of its labels before the night run?
   Suggested: yes, the first 50 only.
5. **Labeller model**: Haiku (cheapest, as asked), or Sonnet for better judgement on hard pictures at a higher cost.
