"""Per-picture sidecars the desktop tagger reads, next to each downloaded picture in the batch's work folder:
  <id>.view.jpg     the picture upright (EXIF rotation applied, HEIC decoded), long edge at most 2048 px: the pixels
                    the app's code measures (the phone decodes upright too; desktop Java can't read HEIC)
  <id>.prep.json    {"w", "h"}: the picture's own size, upright
  <id>.mirage.json  Mirage's answer (cactus-compute 4.2.6, the app's model and options, at the app's 1600 px)
  <id>.ocr.json     the words from the app's Tesseract page in Chromium (tools/test_ocr_page.py)
Pictures that already have a sidecar keep it.  usage: prep.py <work dir> <batch csv> <mirage.cact>"""
import csv, glob, json, os, shutil, subprocess, sys, tempfile, time
from PIL import Image, ImageOps
import pillow_heif
pillow_heif.register_heif_opener()
HERE = os.path.dirname(os.path.abspath(__file__))
OPTIONS = {"sections": ["scene", "objects", "text"], "fields": ["score", "bbox"]}
SIDE = (".view.jpg", ".prep.json", ".mirage.json", ".ocr.json")

def original(work, fid):
    for p in glob.glob(os.path.join(work, glob.escape(fid) + ".*")):
        if not p.endswith(SIDE): return p
    return None

def main(work, batch, weights):
    rows = list(csv.DictReader(open(batch, newline="", encoding="utf-8")))
    pics, missing = [], []
    for r in rows:
        p = original(work, r["file_id"])
        (pics if p else missing).append((r["file_id"], p))
    mirage = None
    for fid, p in pics:
        base = os.path.join(work, fid)
        if not os.path.exists(base + ".view.jpg"):
            im = ImageOps.exif_transpose(Image.open(p)).convert("RGB")
            json.dump({"w": im.width, "h": im.height}, open(base + ".prep.json", "w"))
            im.thumbnail((2048, 2048), Image.Resampling.LANCZOS)
            im.save(base + ".view.jpg", "JPEG", quality=95)
        if not os.path.exists(base + ".mirage.json"):
            if mirage is None:
                from cactus.agent.mirage import Mirage
                mirage = Mirage(weights=weights)
            im = Image.open(base + ".view.jpg").convert("RGB"); im.thumbnail((1600, 1600), Image.Resampling.BILINEAR)
            t = time.time()
            try: out = json.dumps(mirage.describe(im, options=OPTIONS))
            except Exception as e: print("mirage failed", fid, e); continue
            open(base + ".mirage.json", "w").write(out)
            print("mirage", fid, round(time.time() - t, 1), "s")
    todo = [(fid, os.path.join(work, fid)) for fid, _ in pics if not os.path.exists(os.path.join(work, fid) + ".ocr.json")]
    if todo:
        tmp = tempfile.mkdtemp(prefix="ocr")
        subprocess.run([sys.executable, os.path.join(HERE, "..", "test_ocr_page.py"), tmp] + [b + ".view.jpg" for _, b in todo], check=True)
        for i, (fid, b) in enumerate(todo, 1):
            if os.path.exists(os.path.join(tmp, f"{i}.json")): shutil.move(os.path.join(tmp, f"{i}.json"), b + ".ocr.json")
        shutil.rmtree(tmp, ignore_errors=True)
    print(f"prep: {len(pics)} pictures ready, {len(missing)} not downloaded" + (": " + " ".join(f for f, _ in missing) if missing else ""))

if __name__ == "__main__":
    main(*sys.argv[1:4])
