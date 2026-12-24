# Dataset tools

Tools for the labelled image dataset (plan: [`dataset/PLAN.md`](../../dataset/PLAN.md)). They live outside `app/`:
the app doesn't change and no release is needed.

| File | What it does |
|---|---|
| `setup.sh` | Once per machine: Python venv in `build/dataset/venv` (cactus-compute 4.2.6, Pillow + pillow-heif, Playwright 1.63.0, openpyxl), the app's pinned Mirage model (`build/dataset/mirage.cact`, sha256 checked), and the app's Java code compiled with the tagger (`build/dataset/classes`). The other scripts run it themselves when something is missing. |
| `make_index.py` | Step 1: picks the pictures **at random** from the full Drive listing (`dataset/index/all-images.csv`) and writes `dataset/index/batch-BB.csv` and `images.xlsx`. |
| `analyze.sh` | **The storage analysis on desktop**: runs `prep.py`, then `Tagger.java`, on one batch's pictures → `tags.jsonl`. |
| `prep.py` | Per picture: the upright pixels (EXIF rotation applied, HEIC decoded), its size, Mirage's answer and the text reader's words, as sidecars. |
| `Tagger.java` | Puts the pictures on a virtual phone and runs the app's own `Scanner`, `UnitBuilder`, `FinalPlan`, `Tags` and `Learner.features`. |
| `make_batch.py` | Merges the labels, the tags and the index rows into `dataset/batches/batch-BB.xlsx` and `.csv`. |
| `run_batch.sh` | One finished batch: checks the labels, runs `analyze.sh`, writes the Excel, updates `progress.json`, commits and pushes. |

## Pick the pictures (Step 1)

```bash
# dataset/index/all-images.csv comes from the index agent (dataset/prompts/indexer.md): every picture in Drive
build/dataset/venv/bin/python tools/dataset/make_index.py            # target and batch size from dataset/progress.json
build/dataset/venv/bin/python tools/dataset/make_index.py --target 1000
```

- **Random pick:** it drops repeated copies (same name and size) and non-pictures, then shuffles with the seed saved in
  `progress.json`. The same seed always gives the same pick.
- **Batches:** each batch of 50 gets about the same mix of camera, WhatsApp, screenshots and other pictures.

## Run the analysis

```bash
tools/dataset/setup.sh                                      # once (about a minute)
tools/dataset/analyze.sh dataset/work/batch-01 dataset/index/batch-01.csv
# -> dataset/work/batch-01/tags.jsonl, one line per picture:
#    {"file_id", "place", "file_type", "size_kb", "rules_action", "rules_reason", "tags": ["faces=4-8", ...]}
```

- **Input:** the work folder holds the downloaded pictures as `<file_id>.<ext>` (the labellers put them there). The CSV
  has the columns `n,file_id,file_name,mime_type,created_time,modified_time,size_bytes,link`.
- **Speed:** about 2 s a picture, mostly Mirage.
- **Logs:** `prep.log` and `tagger.log` are written in the work folder.
- **Re-runs:** pictures that already have sidecars aren't looked at again.

What the analysis can't know from Drive, and how it guesses:
- **Phone folder:** from the file name. `IMG-…-WA…` = WhatsApp images, `Screenshot…` = screenshots, `IMG_`/`PXL_` =
  camera, anything else = Pictures.
- **File date:** the earlier of Drive's created and modified times. The app reads the photo's own EXIF date itself.
- **"Now":** the time of the run.
- **Bursts and duplicates:** found only among the pictures of the same batch.

## A whole batch (Step 2)

```bash
tools/dataset/run_batch.sh 01               # check labels, analyse, Excel, progress.json, commit, push, clean up
tools/dataset/run_batch.sh 01 --no-commit   # the same, but only writes the files (for testing)
```

Exit code 2 means labels are missing or wrong; it prints which ones, and nothing is written.
