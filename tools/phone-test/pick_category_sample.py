#!/usr/bin/env python3
"""Pick the pictures for the phone's photo category test (docs/phone-test/TEST-PLAN-4.6.1.md, T24).

Reads the labelled Drive dataset v2 (dataset/v2/batches/batch-*.csv: the "Photos dataset" folder in the owner's
Google Drive, tagged on a desktop with the same sorting code as the app) and writes a fixed sample, stratified by
the desktop's picture category, in three rounds that match how the Algorithm Lab treats a picked picture:

  A  WhatsApp images (IMG-YYYYMMDD-WAnnnn names: the Lab treats them as WhatsApp images by their name)
  B  camera and Pictures-folder photos with other names (picked with "Treat as: Camera photo")
  C  screenshots (Screenshot... names: the Lab treats them as screenshots by their name)

The Lab takes at most 20 pictures at a time, so each round has at most 20. Nothing is downloaded here: the output
lists Drive file ids and names that are already in the repository's dataset files.

  python3 tools/phone-test/pick_category_sample.py            # writes docs/phone-test/category-sample.csv
"""
import csv
import glob
import os
import random
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
OUT = os.path.join(ROOT, "docs", "phone-test", "category-sample.csv")
WA = re.compile(r"img-\d{8}-wa\d+.*\.(jpe?g|webp|png)$")
SEED = 4601          # fixed: the same sample every time
ROUND_SIZE = {"A": 20, "B": 20, "C": 6}
# Rare categories first, so every category the desktop found is covered; people and photo fill the rest.
ORDER = ["qr", "accidental", "graphic", "document", "screenshot", "greeting", "id", "photo", "people"]


def load_rows():
    rows = []
    for path in sorted(glob.glob(os.path.join(ROOT, "dataset", "v2", "batches", "batch-*.csv"))):
        with open(path, encoding="utf-8") as f:
            rows.extend(csv.DictReader(f))
    return rows


def round_of(r):
    name = r["file_name"].lower()
    if r.get("id_document", "no") != "no":
        return None                      # never move an ID document to the phone for a test
    if r["place"] == "wa_image" and WA.match(name):
        return "A"
    if r["place"] in ("camera", "pictures") and not WA.match(name) and not name.startswith("screenshot"):
        return "B"
    if r["place"] == "screenshot" and name.startswith("screenshot"):
        return "C"
    return None


def pick(rows, size, rng):
    by_cat = {}
    for r in rows:
        by_cat.setdefault(r["category"], []).append(r)
    for v in by_cat.values():
        rng.shuffle(v)
    cats = sorted(by_cat, key=lambda c: ORDER.index(c) if c in ORDER else len(ORDER))
    chosen = []
    # one of each category first, then round robin in the same order until the round is full
    while len(chosen) < size and any(by_cat[c] for c in cats):
        for c in cats:
            if by_cat[c] and len(chosen) < size:
                chosen.append(by_cat[c].pop())
    return chosen


def main():
    rows = load_rows()
    if not rows:
        sys.exit("no dataset/v2/batches/batch-*.csv found: run this on the branch that holds dataset v2")
    rng = random.Random(SEED)
    out = []
    for rnd, size in ROUND_SIZE.items():
        group = [r for r in rows if round_of(r) == rnd]
        for r in sorted(pick(group, size, rng), key=lambda r: (r["category"], r["file_name"])):
            out.append({"round": rnd, "file_name": r["file_name"], "file_id": r["file_id"], "place": r["place"],
                        "desktop_category": r["category"], "desktop_mirage_category": r.get("mirage_category", ""),
                        "agent_label": r["label"]})
    with open(OUT, "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(out[0]))
        w.writeheader()
        w.writerows(out)
    for rnd in ROUND_SIZE:
        cats = {}
        for r in out:
            if r["round"] == rnd:
                cats[r["desktop_category"]] = cats.get(r["desktop_category"], 0) + 1
        print(rnd, sum(cats.values()), dict(sorted(cats.items())))
    print("wrote", os.path.relpath(OUT, ROOT))


if __name__ == "__main__":
    main()
