#!/usr/bin/env bash
# One batch, after its labellers finished: checks the labels, runs prep (Mirage, text) and the tagger, writes
# dataset/batches/batch-BB.xlsx and .csv, updates dataset/progress.json, commits and pushes, deletes the work folder.
# Prints one line at the end. Exit 2 = labels missing or wrong (nothing written; the orchestrator re-runs labellers).
#   usage: [DS=dataset/v2] tools/dataset/run_batch.sh BB [--no-commit]   (--no-commit: write the files only, keep the work folder)
#   DS is the dataset folder (default dataset; dataset/v2 is the second Drive account)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"; cd "$ROOT"
BB=$(printf "%02d" "$((10#$1))"); COMMIT=1; [ "${2:-}" = "--no-commit" ] && COMMIT=0
DS=${DS:-dataset}; export DS
CSV=$DS/index/batch-$BB.csv; W=$DS/work/batch-$BB; OUT=$DS/batches/batch-$BB; PY=build/dataset/venv/bin/python
[ -f "$CSV" ] || { echo "batch $BB: no $CSV" >&2; exit 1; }
[ -x $PY ] || tools/dataset/setup.sh >/dev/null
export REDACT_IDS=$($PY -c "import json,sys; print(1 if json.load(open(sys.argv[1])).get('redact_id_documents') else 0)" $DS/progress.json)
# labels first: nothing else runs on a batch that is not fully labelled
$PY tools/dataset/make_batch.py "$CSV" "$W" "/tmp/check-$BB" >/dev/null || { $PY tools/dataset/make_batch.py "$CSV" "$W" "/tmp/check-$BB"; exit 2; }
rm -f /tmp/check-$BB.*
# every row's picture must be in the work folder, or the tagger silently leaves it untagged
NOIMG=$(awk -F, 'NR>1 {print $2}' "$CSV" | while read -r id; do compgen -G "$W/$id.*" >/dev/null || echo "$id"; done)
[ -z "$NOIMG" ] || { echo "images not ready: $(echo $NOIMG | wc -w) labelled but not downloaded: $(echo $NOIMG)"; exit 2; }
tools/dataset/analyze.sh "$W" "$CSV" >/dev/null
mkdir -p $DS/batches
SUMMARY=$($PY tools/dataset/make_batch.py "$CSV" "$W" "$OUT")
FIRST=$(awk -F, 'NR==2 {print $1}' "$CSV"); LAST=$(awk -F, 'END {print $1}' "$CSV")
$PY - "$BB" "$FIRST" "$LAST" <<'EOF'
import json, sys, datetime
import os; p = os.environ["DS"] + "/progress.json"; d = json.load(open(p))
d["batches"][sys.argv[1]] = {"rows": f"{sys.argv[2]}-{sys.argv[3]}", "status": "done",
                             "finished": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")}
json.dump(d, open(p, "w"), indent=2); open(p, "a").write("\n")
EOF
if [ $COMMIT = 1 ]; then
  git add "$OUT.xlsx" "$OUT.csv" $DS/progress.json
  git commit -q -m "Dataset${DS#dataset} batch $BB (rows $FIRST-$LAST)"
  for i in 1 2 3 4; do git push -q origin HEAD && break || sleep $((2 ** i)); done
  rm -rf "$W"
fi
echo "batch $BB done: $SUMMARY $( [ $COMMIT = 1 ] && echo '(committed and pushed)' || echo '(not committed)')"
