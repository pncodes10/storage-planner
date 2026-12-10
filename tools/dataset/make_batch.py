"""Merges one batch: the labellers' labels-part*.jsonl, the tagger's tags.jsonl and the batch's index rows into
dataset/batches/batch-BB.xlsx and .csv. Checks first that every row of the batch has exactly one label.
Columns: image_link, label, tags (JSON array), reason, confidence, file_name, file_id, place, file_type, size_kb,
rules_action, rules_reason, then one column per tag (a tag given several times, like mirage_objects, joined with ", ").
usage: make_batch.py <batch csv> <work dir> <out base (no extension)>   exit 2 = labels missing or wrong"""
import csv, glob, json, os, re, sys
from openpyxl import Workbook
from openpyxl.styles import Font
from openpyxl.utils import get_column_letter

LABELS = {"delete", "compress", "extra_compress"}
# REDACT_IDS=1 (run_batch.sh sets it when the dataset's progress.json has "redact_id_documents": true): for an ID
# document (the labeller's "id_document": true, the tagger's id_document=yes, or ID words in the name or reason) the
# file name and reason are replaced, and in every row long digit runs in the reason are masked, so nothing from an
# identity card ends up in a public file.
REDACT = os.environ.get("REDACT_IDS") == "1"
ID_WORDS = re.compile(r"(?i)a+dh?a+r|\bpan\b|pan.?card|passport|licen[cs]e|voter|identity|\bid\b.?card|\bkyc\b")
FIXED = ["image_link", "label", "tags", "reason", "confidence", "file_name", "file_id", "place", "file_type", "size_kb",
         "rules_action", "rules_reason"]

def main(batch, work, out):
    rows = list(csv.DictReader(open(batch, newline="", encoding="utf-8")))
    ids = [r["file_id"] for r in rows]
    labels, problems = {}, []
    for p in sorted(glob.glob(os.path.join(work, "labels-part*.jsonl"))):
        for ln in open(p, encoding="utf-8"):
            if not ln.strip(): continue
            try: d = json.loads(ln)
            except ValueError: problems.append(f"{os.path.basename(p)}: unreadable line"); continue
            fid = d.get("file_id")
            if fid not in ids: problems.append(f"{fid}: not in this batch")
            elif fid in labels: problems.append(f"{fid}: labelled twice")
            elif d.get("label") not in LABELS: problems.append(f"{fid}: label {d.get('label')!r}")
            else: labels[fid] = d
    missing = [f for f in ids if f not in labels]
    if missing: problems.append(f"{len(missing)} without a label: " + " ".join(missing))
    if problems:
        print("labels not ready:\n  " + "\n  ".join(problems)); sys.exit(2)
    tags = {}
    tp = os.path.join(work, "tags.jsonl")
    if os.path.exists(tp):
        for ln in open(tp, encoding="utf-8"):
            d = json.loads(ln); tags[d["file_id"]] = d
    cols, table = [], []
    for r in rows:
        lab, t = labels[r["file_id"]], tags.get(r["file_id"], {})
        per = {}
        for s in t.get("tags", []):
            k, _, v = s.partition("=")
            if k in FIXED: continue
            if k not in cols: cols.append(k)
            per[k] = per[k] + ", " + v if k in per else v
        name, reason = r["file_name"], lab.get("reason", "")
        if REDACT:
            reason = re.sub(r"\d[\d -]{4,}\d", "#", reason)
            if lab.get("id_document") is True or "id_document=yes" in t.get("tags", []) or ID_WORDS.search(name + " " + reason):
                name, reason = "(ID document)", "ID document (name and reason removed)"
        table.append(({
            "image_link": r["link"], "label": lab["label"], "tags": json.dumps(t.get("tags", [])),
            "reason": reason, "confidence": lab.get("confidence", ""), "file_name": name,
            "file_id": r["file_id"], "place": t.get("place", ""), "file_type": t.get("file_type", ""), "size_kb": t.get("size_kb", ""),
            "rules_action": t.get("rules_action", t.get("error", "not tagged")), "rules_reason": t.get("rules_reason", ""),
        }, per))
    head = FIXED + cols
    with open(out + ".csv", "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f); w.writerow(head)
        for fixed, per in table: w.writerow([fixed[c] for c in FIXED] + [per.get(c, "") for c in cols])
    wb = Workbook(); ws = wb.active; ws.title = os.path.basename(out)
    ws.append(head)
    for c in ws[1]: c.font = Font(bold=True)
    for fixed, per in table:
        ws.append([fixed[c] for c in FIXED] + [per.get(c, "") for c in cols])
        cell = ws.cell(row=ws.max_row, column=1); cell.hyperlink = fixed["image_link"]; cell.style = "Hyperlink"
    ws.freeze_panes = "C2"
    for i, h in enumerate(head, 1): ws.column_dimensions[get_column_letter(i)].width = 60 if h == "tags" else max(12, min(40, len(h) + 4))
    wb.save(out + ".xlsx")
    counts = {l: sum(1 for f, _ in table if f["label"] == l) for l in sorted(LABELS)}
    untagged = sum(1 for f, _ in table if f["rules_action"] in ("not tagged", "not analysed"))
    print(f"batch written: {len(table)} rows, {counts}" + (f", {untagged} without tags" if untagged else ""))

if __name__ == "__main__":
    main(*sys.argv[1:4])
