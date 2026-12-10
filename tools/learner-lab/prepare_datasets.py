#!/usr/bin/env python3
"""Turns the labelled Drive datasets (dataset/batches, dataset/v2/batches) into training files in the form the trainer
and the owner's own "Train the model" export use (dataset/test-dataset/): one row per picture, tags space-separated.

usage: prepare_datasets.py [OUT_DIR]      (default dataset/train)

What it changes, and nothing else:
- Labels, to match the owner's phone labels: compress -> keep, extra_compress -> compress, delete -> delete.
  The labeller's own label stays in the `dataset_label` column.
- Place (quick fix): Drive has no phone folders, so the tagger guessed the place from the file name and counted
  camera names like 20260726_135538.jpg as "pictures". Those rows get place/area=camera, source=camera_photo and
  camera_photo=yes. Tags that also depend on the place and the pixels (category, blur, motion_photo) are not redone:
  that needs the pictures again.
- v1's webcam test frames (img-NNNNN.jpg, 718 near-identical pictures of one scene) are left out.
Everything else (tags, rules' suggestion, confidence) is copied as it is.
"""
import csv, glob, json, os, re, sys, collections

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..')
SETS = [('v1', 'dataset'), ('v2', 'dataset/v2')]
LABELS = {'compress': 'keep', 'extra_compress': 'compress', 'delete': 'delete'}
CAMERA_NAME = re.compile(r'^\d{8}_\d{6}(\(\d+\)|~\d+)?\.(jpe?g|heic|png)$', re.I)
WEBCAM_FRAME = re.compile(r'^img-\d+\.jpg$', re.I)
COLS = ['n', 'id', 'place', 'file_type', 'size_kb', 'label', 'rules_action', 'rules_reason', 'tags',
        'dataset', 'dataset_label', 'confidence', 'file_name', 'place_fixed']


def camera_fix(tags):
    out = []
    for t in tags:
        k = t.split('=', 1)[0]
        out.append({'area': 'area=camera', 'source': 'source=camera_photo', 'camera_photo': 'camera_photo=yes'}.get(k, t))
    return out


def main():
    out_dir = os.path.join(ROOT, sys.argv[1] if len(sys.argv) > 1 else 'dataset/train')
    os.makedirs(out_dir, exist_ok=True)
    for name, ds in SETS:
        rows = [r for p in sorted(glob.glob(os.path.join(ROOT, ds, 'batches', 'batch-*.csv')))
                for r in csv.DictReader(open(p, encoding='utf-8'))]
        kept, dropped, fixed = [], 0, 0
        for r in rows:
            if WEBCAM_FRAME.match(r['file_name']):
                dropped += 1
                continue
            tags = [t.replace(' ', '_') for t in json.loads(r['tags'])]
            place, was = r['place'], False
            if place == 'pictures' and CAMERA_NAME.match(r['file_name']):
                tags, place, was = camera_fix(tags), 'camera', True
                fixed += 1
            kept.append({'n': len(kept) + 1, 'id': r['file_id'], 'place': place, 'file_type': r['file_type'],
                         'size_kb': r['size_kb'], 'label': LABELS[r['label']], 'rules_action': r['rules_action'],
                         'rules_reason': r['rules_reason'], 'tags': ' '.join(tags), 'dataset': name,
                         'dataset_label': r['label'], 'confidence': r['confidence'], 'file_name': r['file_name'],
                         'place_fixed': 'yes' if was else 'no'})
        path = os.path.join(out_dir, name + '.csv')
        with open(path, 'w', encoding='utf-8', newline='') as f:
            w = csv.DictWriter(f, fieldnames=COLS)
            w.writeheader()
            w.writerows(kept)
        print(f"{name}: {len(kept)} rows ({dropped} webcam frames left out, {fixed} places fixed to camera); labels "
              + ", ".join(f"{k} {v}" for k, v in sorted(collections.Counter(r['label'] for r in kept).items()))
              + "; places " + ", ".join(f"{k} {v}" for k, v in collections.Counter(r['place'] for r in kept).most_common())
              + f" -> {os.path.relpath(path, ROOT)}")


if __name__ == '__main__':
    main()
