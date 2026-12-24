"""Step 1 of the dataset plan: picks the pictures at random from the full Drive listing and splits them into batches.
Input: dataset/index/all-images.csv (file_id,file_name,mime_type,created_time,modified_time,size_bytes,link), every
picture the owner has in Drive, written by the index agent.
  - keeps JPEG, PNG, WebP and HEIC/HEIF; drops repeated copies (same file name and size: only the first one stays);
  - shuffles with the seed in dataset/progress.json ("seed"; one is drawn and saved the first time), so a re-run picks
    exactly the same pictures;
  - takes the first <target> of the shuffled list (progress.json "target_images", or all of them when there are fewer);
  - deals them into batches of <batch_size> so each batch has about the same mix of places (camera, WhatsApp,
    screenshots, other, guessed from the file name) as the whole pick, in random order inside each batch.
Output: dataset/index/batch-BB.csv (n,file_id,file_name,mime_type,created_time,modified_time,size_bytes,link) and
dataset/index/images.xlsx (one tab of 50 per batch).   usage: make_index.py [--target N]"""
import csv, json, os, random, re, sys
from openpyxl import Workbook
from openpyxl.styles import Font

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
DS = os.path.join(ROOT, os.environ.get("DS", "dataset"))   # dataset folder: DS=dataset/v2 for the second account
IDX, PROG = os.path.join(DS, "index"), os.path.join(DS, "progress.json")
TYPES = {"image/jpeg", "image/png", "image/webp", "image/heic", "image/heif"}
COLS = ["n", "file_id", "file_name", "mime_type", "created_time", "modified_time", "size_bytes", "link"]

def place(name):   # the same guess as Tagger.folder
    if re.match(r"(?i)IMG-\d{8}-WA\d+", name): return "whatsapp"
    if name.lower().startswith("screenshot"): return "screenshots"
    if re.match(r"(?i)(IMG|PXL)_", name): return "camera"
    return "other"

def main():
    prog = json.load(open(PROG))
    if "--target" in sys.argv: prog["target_images"] = int(sys.argv[sys.argv.index("--target") + 1])
    if "seed" not in prog: prog["seed"] = random.SystemRandom().randrange(1, 2**31)
    json.dump(prog, open(PROG, "w"), indent=2); open(PROG, "a").write("\n")
    target, size = prog["target_images"], prog["batch_size"]

    rows, seen = [], set()
    for r in csv.DictReader(open(os.path.join(IDX, "all-images.csv"), newline="", encoding="utf-8")):
        if r["mime_type"] not in TYPES or r["file_id"] in seen: continue
        key = (r["file_name"], r["size_bytes"])
        if key in seen: continue
        seen.add(key); seen.add(r["file_id"]); rows.append(r)
    rows.sort(key=lambda r: r["file_id"])            # a fixed order before shuffling, whatever order the listing had
    rnd = random.Random(prog["seed"])
    rnd.shuffle(rows)
    pick = rows[:target]

    # deal the pick into batches place by place, so every batch gets about the same share of each place
    nb = (len(pick) + size - 1) // size
    batches = [[] for _ in range(nb)]
    by = {}
    for r in pick: by.setdefault(place(r["file_name"]), []).append(r)
    i = 0
    for p in sorted(by):
        for r in by[p]:
            while len(batches[i % nb]) >= size: i += 1
            batches[i % nb].append(r); i += 1
    wb = Workbook(); wb.remove(wb.active)
    n = 0
    for b, rs in enumerate(batches, 1):
        rnd.shuffle(rs)
        ws = wb.create_sheet(f"batch-{b:02d}"); ws.append(COLS)
        for c in ws[1]: c.font = Font(bold=True)
        with open(os.path.join(IDX, f"batch-{b:02d}.csv"), "w", newline="", encoding="utf-8") as f:
            w = csv.writer(f); w.writerow(COLS)
            for r in rs:
                n += 1
                line = [n] + [r[c] for c in COLS[1:]]
                w.writerow(line); ws.append(line)
                cell = ws.cell(row=ws.max_row, column=len(COLS)); cell.hyperlink = r["link"]; cell.style = "Hyperlink"
    wb.save(os.path.join(IDX, "images.xlsx"))
    mix = {p: len(v) for p, v in sorted(by.items())}
    print(f"index: {len(rows)} pictures in Drive (copies dropped), {len(pick)} picked at random (seed {prog['seed']}), "
          f"{nb} batches, places {mix}")

if __name__ == "__main__":
    main()
