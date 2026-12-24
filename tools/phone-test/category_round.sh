#!/usr/bin/env bash
# One round of the photo category test (docs/phone-test/TEST-PLAN-4.6.1.md, T24), driven through Phone Pilot.
#   export PHONE_PAIRING="bridge:https://ADDRESS.trycloudflare.com#TOKEN"     (never commit it)
#   tools/phone-test/category_round.sh A        # then B, then C
# Needs the round's pictures in Download/SP-CategoryTest/<round>/ on the phone (see the plan, T24 preparation).
# Reads only: the Lab works on its own copies of the picked pictures; nothing on the phone is changed or deleted.
set -u
ROUND="${1:?round A, B or C}"
PP="${PHONECTL:-$(ls -d /home/user/*/phonectl.py /home/claude/*/phonectl.py /home/claude/*/*/phonectl.py 2>/dev/null | head -1)}"
[ -n "$PP" ] || { echo "phonectl.py not found: set PHONECTL"; exit 2; }
export PHONE_APP="com.storageplanner,com.google.android.documentsui"
C="timeout 100 python3 $PP"
OUT="${OUT_DIR:-.}/category-round-$ROUND.txt"

stop() { echo "STOPPED: $1"; $C status "" observe=false >/dev/null 2>&1; exit 1; }
check() { grep -q '^error' /tmp/sp-last.txt && stop "$1: $(head -1 /tmp/sp-last.txt)"; grep -q 'app=com.anthropic.claude' /tmp/sp-last.txt && stop "the Claude app is in front"; true; }

$C status "Storage Planner: category test, round $ROUND" observe=false
$C launch_app com.storageplanner labels=false > /tmp/sp-last.txt; check "open the app"
$C scroll_to text="Algorithm Lab" exact=true observe=false > /tmp/sp-last.txt; check "find Algorithm Lab"
$C tap_text text="Algorithm Lab" exact=true labels=false > /tmp/sp-last.txt; check "open Algorithm Lab"
# A fresh Lab session has no pictures picked; clear the results so only this round's text is read back.
$C tap_text text="Pick pictures" exact=true labels=false > /tmp/sp-last.txt; check "open the picker"
$C ask_user "Storage Planner test: in the picker open Download > SP-CategoryTest > $ROUND, select all its pictures (long-press one, then Select all), tap Select, then tap Done here" wait=80 > /tmp/sp-last.txt
for i in 1 2 3; do grep -q "Done" /tmp/sp-last.txt && break; $C ask_user wait=80 > /tmp/sp-last.txt; done
$C get_screen labels=false > /tmp/sp-last.txt; check "back in the Lab"
if [ "$ROUND" = "B" ]; then
  # Round B is camera and Pictures-folder photos: the Lab must treat them as camera photos.
  for i in 1 2 3 4; do grep -q "Treat as: Camera photo" /tmp/sp-last.txt && break
    $C tap_text text="Treat as:" labels=false > /tmp/sp-last.txt; check "set Treat as"; done
  grep -q "Treat as: Camera photo" /tmp/sp-last.txt || stop "could not set Treat as: Camera photo"
fi
$C scroll_to text="Rules on each picture" exact=true observe=false > /tmp/sp-last.txt; check "find Rules on each picture"
$C tap_text text="Rules on each picture" exact=true observe=false > /tmp/sp-last.txt; check "start"
$C wait_for text="Rules on each picture" exact=true enabled=true timeout=600 observe=false > /tmp/sp-last.txt; check "wait for the run"
$C scroll_to text="PICTURE CATEGORY" observe=false > /tmp/sp-last.txt; check "find the results"
$C get_text text="PICTURE CATEGORY" | tail -n +2 > "$OUT"
$C status "" observe=false >/dev/null
echo "saved $OUT ($(grep -c 'PICTURE CATEGORY' "$OUT") pictures). Compare: python3 tools/phone-test/compare_categories.py $OUT"
