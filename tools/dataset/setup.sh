#!/usr/bin/env bash
# Gets everything the dataset tagger needs (idempotent; a fresh cloud session runs it once):
#   build/dataset/venv     Python with cactus-compute 4.2.6 (Mirage), Pillow + pillow-heif, Playwright, openpyxl
#   build/dataset/mirage.cact   the app's pinned Mirage model (same revision and sha256 as MirageModel.java)
#   build/dataset/classes  the app's core code + the desktop platform + tools/dataset/Tagger.java, compiled
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"; cd "$ROOT"
B=build/dataset; mkdir -p $B
if [ ! -x $B/venv/bin/python ]; then python3 -m venv $B/venv; fi
$B/venv/bin/pip install -q cactus-compute==4.2.6 pillow pillow-heif "playwright==1.63.0" openpyxl
MODEL_REV=76c1e9e53381aca8fc3843c636216c96ff220122
WANT=$(awk '$2 == "mirage.cact" {print $1}' tools/mirage/files.sha256)
if [ ! -f $B/mirage.cact ] || [ "$(sha256sum $B/mirage.cact | cut -d' ' -f1)" != "$WANT" ]; then
  for i in 1 2 3 4; do curl -fsSL --retry 3 -o $B/mirage.cact.part \
      "https://huggingface.co/Cactus-Compute/mirage/resolve/$MODEL_REV/mirage.cact" && break || sleep $((i * 5)); done
  [ "$(sha256sum $B/mirage.cact.part | cut -d' ' -f1)" = "$WANT" ] || { echo "mirage.cact: wrong sha256" >&2; exit 1; }
  mv $B/mirage.cact.part $B/mirage.cact
fi
T=app/src/main/java/com/storageplanner/tools; J=jvmtest/com/storageplanner/test
rm -rf $B/classes
javac -encoding UTF-8 -nowarn -d $B/classes \
  $(find app/src/main/java/com/storageplanner/core app/src/main/java/com/google -name "*.java") \
  $T/MotionPhoto.java $T/CopyPaths.java $T/PdfWriter.java \
  $J/JvmPlatform.java $J/CategoryTest.java tools/dataset/Tagger.java
echo "dataset tools ready"
