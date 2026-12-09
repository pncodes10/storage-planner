#!/usr/bin/env bash
# The storage analysis on desktop: runs the app's own algorithm on the pictures of one batch and writes their tags.
#   1. setup (once per machine): Python venv, Mirage model, the app's Java code compiled      -> build/dataset/
#   2. prep: per picture the upright pixels, Mirage's answer and the text reader's words     -> sidecars in the work folder
#   3. tagger: a virtual phone scanned by the app's Scanner/UnitBuilder/FinalPlan/Tags        -> <work>/tags.jsonl
# usage: tools/dataset/analyze.sh <work folder with <file_id>.<ext> pictures> <batch csv>
# See tools/dataset/README.md.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"; cd "$ROOT"
W=$1; CSV=$2; PY=build/dataset/venv/bin/python
[ -x $PY ] && [ -f build/dataset/mirage.cact ] && [ -d build/dataset/classes ] || tools/dataset/setup.sh >/dev/null
$PY tools/dataset/prep.py "$W" "$CSV" build/dataset/mirage.cact > "$W/prep.log" 2>&1 || { tail -5 "$W/prep.log" >&2; exit 1; }
java -cp build/dataset/classes com.storageplanner.test.Tagger "$W" "$CSV" "$W/tags.jsonl" 2>&1 | grep -v "^Picked up" | tee "$W/tagger.log"
[ -s "$W/tags.jsonl" ] || { echo "tagger wrote nothing" >&2; exit 1; }
