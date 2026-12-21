# Phone tests through Phone Pilot

The plan is [docs/phone-test/TEST-PLAN-4.6.1.md](../../docs/phone-test/TEST-PLAN-4.6.1.md). This folder holds what it runs.

| File | What |
|---|---|
| `scripts/*.yaml` | Replayable Phone Pilot scripts, one per test group (`python3 phonectl.py run scripts/01-version.yaml`). They only open screens and check text; none taps Clean up now, Delete or a training label. |
| `pick_category_sample.py` | Picks the 46 pictures for the photo category test from `dataset/v2/batches/` into `docs/phone-test/category-sample.csv` (fixed seed). |
| `category_round.sh A\|B\|C` | Runs one round of the category test in the Algorithm Lab and saves the Lab's text. Needs `PHONE_PAIRING`. |
| `compare_categories.py` | Compares the phone's categories with the desktop's and writes `docs/phone-test/results/category-YYYYMMDD.csv`. |

Phone Pilot: https://github.com/pncodes10/Phone-pilot (`phonectl.py`). Set the pairing once per session:

```
export PHONE_PAIRING="bridge:https://ADDRESS.trycloudflare.com#TOKEN"   # never commit it
python3 /path/to/phonectl.py run tools/phone-test/scripts/01-version.yaml
```

The scripts were checked against `phonectl.py`'s script parser (every step is valid) but have not run on the phone
yet: some on-screen positions (how far to scroll) may need a tweak on the first run.
