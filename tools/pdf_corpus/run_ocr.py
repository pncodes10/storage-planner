"""Draws page 1 of each corpus PDF and reads it as the phone does, for PdfCorpusTest.

The phone (AndroidPlatform.pdfPage, PdfCheck.look) draws page 1 on white with its long edge at PdfCheck.EDGE (1600 px),
compresses it to JPEG 92 and reads it with the bundled tesseract.js page (assets/ocr, English). Here page 1 is drawn
with pdftoppm (poppler, not Android's PdfRenderer/pdfium) and read with tools/test_ocr_page.py, which runs that same
tesseract.js page in Chromium. A PDF pdftoppm cannot draw (password, damage, no pages) gets no words, like a PDF
PdfRenderer refuses on the phone: the name alone decides.

Writes <out>/ocr/<id>.json (the reader's words, as the app receives them), <id>.grey.json (page 1 in greyscale) and
<id>.p2.json (page 2, when there is one); PdfCorpusTest uses those only where the phone would read them (PdfCheck.read).
Also <out>/pages.tsv (id, status READ/NOT_READ, page width x height drawn, render ms, read ms, note, page count).
usage: run_ocr.py <out dir>   (after make_corpus.py <out dir>)
"""
import os, subprocess, sys, time

EDGE = 1600
HERE = os.path.dirname(os.path.abspath(__file__))
READER = os.path.join(HERE, "..", "test_ocr_page.py")


def main(out):
    rows = [l.rstrip("\n").split("\t") for l in open(os.path.join(out, "manifest.tsv"), encoding="utf-8") if not l.startswith("#")]
    pages, odir = os.path.join(out, "pages"), os.path.join(out, "ocr")
    os.makedirs(pages, exist_ok=True); os.makedirs(odir, exist_ok=True)
    info, pics = {}, []          # pics: (id, suffix, png); suffix "" = page 1, ".grey" = page 1 in greyscale, ".p2" = page 2
    for r in rows:
        cid, name = r[0], r[1]
        pdf = os.path.join(out, "pdfs", name)
        t = time.time()
        p = subprocess.run(["pdftoppm", "-f", "1", "-l", "1", "-scale-to", str(EDGE), "-png", "-singlefile",
                            pdf, os.path.join(pages, cid)], capture_output=True, text=True)
        ms = (time.time() - t) * 1000
        png = os.path.join(pages, cid + ".png")
        if p.returncode == 0 and os.path.exists(png):
            from PIL import Image
            w, h = Image.open(png).size
            n = 0
            q = subprocess.run(["pdfinfo", pdf], capture_output=True, text=True)
            for line in q.stdout.splitlines():
                if line.startswith("Pages:"):
                    n = int(line.split()[1])
            info[cid] = ["READ", "%dx%d" % (w, h), "%.0f" % ms, "", "", str(n)]
            pics.append((cid, "", png))
            # the phone reads these only when page 1 gives few words (PdfCheck.read); PdfCorpusTest applies the same test
            g = os.path.join(pages, cid + ".grey")
            if subprocess.run(["pdftoppm", "-f", "1", "-l", "1", "-scale-to", str(EDGE), "-png", "-gray", "-singlefile", pdf, g],
                              capture_output=True).returncode == 0 and os.path.exists(g + ".png"):
                pics.append((cid, ".grey", g + ".png"))
            if n > 1:
                p2 = os.path.join(pages, cid + ".p2")
                if subprocess.run(["pdftoppm", "-f", "2", "-l", "2", "-scale-to", str(EDGE), "-png", "-singlefile", pdf, p2],
                                  capture_output=True).returncode == 0 and os.path.exists(p2 + ".png"):
                    pics.append((cid, ".p2", p2 + ".png"))
        else:
            info[cid] = ["NOT_READ", "-", "%.0f" % ms, "", (p.stderr.strip().splitlines() or ["no page"])[-1][:80], "0"]
    # read every drawn page in one reader session; the reader prints a line as each page is done
    tmp = os.path.join(out, "ocr_raw")
    t0 = time.time()
    proc = subprocess.Popen([sys.executable, "-u", READER, tmp] + [p for _, _, p in pics], stdout=subprocess.PIPE, text=True)
    last, k = None, 0
    for line in proc.stdout:
        now = time.time()
        if line.startswith("reader ready"):
            print("reader started in %.1f s" % (now - t0)); last = now; continue
        parts = line.split(" ", 2)
        if len(parts) >= 2 and parts[0].isdigit() and parts[1] in ("done", "failed"):
            cid, suf, _ = pics[int(parts[0]) - 1]
            ms = "%.0f" % ((now - last) * 1000); last = now
            if suf == "":
                info[cid][3] = ms
                if parts[1] == "failed":
                    info[cid][4] = "reader failed"
            k += 1
            print("%2d/%d %-22s %s ms" % (k, len(pics), cid + suf, ms))
    if proc.wait() != 0:
        print("reader exited with", proc.returncode)
    for i, (cid, suf, _) in enumerate(pics, 1):
        src = os.path.join(tmp, "%d.json" % i)
        if os.path.exists(src):
            os.replace(src, os.path.join(odir, cid + suf + ".json"))
    with open(os.path.join(out, "pages.tsv"), "w", encoding="utf-8") as f:
        f.write("# id\tstatus\tsize\trender_ms\tread_ms\tnote\tpages\n")
        for r in rows:
            f.write("\t".join([r[0]] + info[r[0]]) + "\n")
    print("pages.tsv written:", sum(1 for v in info.values() if v[0] == "READ"), "read,", sum(1 for v in info.values() if v[0] != "READ"), "not drawn")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
