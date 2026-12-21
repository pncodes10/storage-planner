#!/usr/bin/env python3
"""Compare the phone's picture categories with the desktop's for the category test (TEST-PLAN-4.6.1.md, T24).

Input: the Algorithm Lab's text after "Rules on each picture" (one or more rounds, saved with
`phonectl.py get_text text="PICTURE CATEGORY" | tail -n +2 > round-A.txt`, or the Lab log saved with Save log).
The Lab writes, for each picture:
    PICTURE CATEGORY — IMG-20201220-WA0004.jpg (treated as wa_image)
    ...
      => Accidental shots  (why...)
This script matches each picture to docs/phone-test/category-sample.csv by file name and prints a table,
the agreement per category and overall, and writes docs/phone-test/results/category-YYYYMMDD.csv.

  python3 tools/phone-test/compare_categories.py round-A.txt round-B.txt round-C.txt
"""
import csv
import datetime
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SAMPLE = os.path.join(ROOT, "docs", "phone-test", "category-sample.csv")
# The app's on-screen names (core/PhotoCategory.label) back to their keys.
LABELS = {
    "QR codes & barcodes": "qr", "Receipts": "receipt", "Bills & invoices": "bill", "Documents & text": "document",
    "Payment screenshots": "payment", "One-time codes": "otp", "Tickets & passes": "ticket",
    "Chat screenshots": "chat", "Greetings & forwards": "greeting", "ID documents (sensitive)": "id",
    "Other screenshots": "screenshot", "Accidental shots": "accidental", "People": "people",
    "Photos without faces": "photo", "Graphics & images": "graphic", "Not sorted yet": "",
}
HEAD = re.compile(r"PICTURE CATEGORY\s+\S+\s+(.+?)\s+\(treated as ([a-z_]+)\)")
# The desktop tagging of dataset v2 did not read text, so it never gave these; the phone reads text and can.
TEXT_CATS = {"chat", "payment", "otp", "ticket", "receipt", "bill", "greeting", "id"}
RESULT = re.compile(r"^\s*=>\s+(.+?)(?:\s{2}\(.*)?(?:;\s*date .*)?$")


def parse(text):
    found, name, area = {}, None, None
    for line in text.splitlines():
        m = HEAD.search(line)
        if m:
            name, area = m.group(1), m.group(2)
            continue
        m = RESULT.match(line)
        if m and name:
            label = m.group(1).split(";")[0].strip()
            found[name] = (LABELS.get(label, label), area)
            name = None
    return found


def main(paths):
    if not paths:
        sys.exit(__doc__)
    phone = {}
    for p in paths:
        with open(p, encoding="utf-8") as f:
            phone.update(parse(f.read()))
    with open(SAMPLE, encoding="utf-8") as f:
        sample = list(csv.DictReader(f))
    rows, per = [], {}
    for s in sample:
        got = phone.get(s["file_name"])
        cat, area = got if got else ("", "")
        if not got:
            status = "not run"
        elif cat == s["desktop_category"]:
            status = "same"
        elif cat in TEXT_CATS and s["desktop_category"] in ("screenshot", "document", "graphic", "photo"):
            status = "finer (text read)"
        else:
            status = "DIFFERENT"
        rows.append(dict(s, phone_category=cat, phone_treated_as=area, result=status))
        if got:
            t = per.setdefault(s["desktop_category"], [0, 0])
            t[1] += 1
            t[0] += status != "DIFFERENT"
    ran = [r for r in rows if r["result"] != "not run"]
    same = sum(r["result"] != "DIFFERENT" for r in ran)
    print(f"{'round':5} {'file':30} {'desktop':11} {'phone':11} result")
    for r in rows:
        print(f"{r['round']:5} {r['file_name'][:30]:30} {r['desktop_category']:11} {r['phone_category'] or '-':11} {r['result']}")
    print()
    for c, (ok, n) in sorted(per.items()):
        print(f"  {c:11} {ok}/{n} the same or finer")
    if ran:
        print(f"Overall: {same} of {len(ran)} the same or finer ({100 * same / len(ran):.0f}%); {len(rows) - len(ran)} not run")
    out_dir = os.path.join(ROOT, "docs", "phone-test", "results")
    os.makedirs(out_dir, exist_ok=True)
    out = os.path.join(out_dir, "category-" + datetime.date.today().strftime("%Y%m%d") + ".csv")
    with open(out, "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0]))
        w.writeheader()
        w.writerows(rows)
    print("wrote", os.path.relpath(out, ROOT))
    # Pass mark from the plan: at least 90% the same, and no picture the desktop calls people or document
    # that the phone puts in a category whose rules suggest deleting.
    risky = [r for r in ran if r["desktop_category"] in ("people", "document", "id")
             and r["phone_category"] in ("accidental", "greeting", "otp", "screenshot")]
    for r in risky:
        print("  RISK:", r["file_name"], r["desktop_category"], "->", r["phone_category"])
    return 0 if ran and same >= 0.9 * len(ran) and not risky else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
