#!/usr/bin/env python3
"""Turns the labelled Drive datasets (dataset/batches, dataset/v2/batches) into training files in the form the trainer
and the owner's own "Train the model" export use (dataset/test-dataset/): one row per picture, tags space-separated.

usage: prepare_datasets.py [OUT_DIR]      (default dataset/train)

What it changes, and nothing else:
- Labels are kept as the labeller gave them: delete, compress (same quality, HEIC) and extra_compress (about 480p).
  The models are trained on these three and tested on the owner's phone labels without their 6 "keep" pictures
  (written here as test.csv, 333 rows).
- Place (quick fix): Drive has no phone folders, so the tagger guessed the place from the file name and counted
  camera names like 20260726_135538.jpg as "pictures". Those rows get place/area=camera, source=camera_photo and
  camera_photo=yes. Tags that also depend on the place and the pixels (category, blur, motion_photo) are not redone:
  that needs the pictures again.
- v1's webcam test frames (img-NNNNN.jpg, 718 near-identical pictures of one scene) are left out.
- phone.csv: the owner's later phone labels (PHONE) that are not in the test set, for training; their keep ("leave it
  as it is") counts as compress, the model's "keep it" answer, as in the app's own training.
Everything else (tags, rules' suggestion, confidence) is copied as it is.

Note on mirage_scene: the app now gives one feature per Mirage field ("mirage_scene=time_of_day:day", core/MirageScene,
core/Learner). Rows exported before that carry the old truncated whole scene as one value, which is unusable for this
feature; they are copied as they are (the trainer still leaves mirage_scene out). New exports carry per-field values.
"""
import csv, glob, json, os, re, sys, collections

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..')
SETS = [('v1', 'dataset'), ('v2', 'dataset/v2')]
LABELS = {'compress': 'compress', 'extra_compress': 'extra_compress', 'delete': 'delete'}
TEST = 'dataset/test-dataset/training-20261205-2350.csv'
PHONE = 'dataset/test-dataset/training-20261210-1332.csv'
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
            w = csv.DictWriter(f, fieldnames=COLS, lineterminator='\n')
            w.writeheader()
            w.writerows(kept)
        print(f"{name}: {len(kept)} rows ({dropped} webcam frames left out, {fixed} places fixed to camera); labels "
              + ", ".join(f"{k} {v}" for k, v in sorted(collections.Counter(r['label'] for r in kept).items()))
              + "; places " + ", ".join(f"{k} {v}" for k, v in collections.Counter(r['place'] for r in kept).most_common())
              + f" -> {os.path.relpath(path, ROOT)}")
    rows = [r for r in csv.DictReader(open(os.path.join(ROOT, TEST), encoding='utf-8')) if r['label'] != 'keep']
    path = os.path.join(out_dir, 'test.csv')
    with open(path, 'w', encoding='utf-8', newline='') as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0].keys()), lineterminator='\n')
        w.writeheader()
        w.writerows(rows)
    test_ids = {r['id'] for r in csv.DictReader(open(os.path.join(ROOT, TEST), encoding='utf-8'))}
    phone = [r for r in csv.DictReader(open(os.path.join(ROOT, PHONE), encoding='utf-8')) if r['id'] not in test_ids]
    for r in phone:
        if r['label'] == 'keep': r['label'] = 'compress'
    phone = [r for r in phone if r['label'] in LABELS]
    for r in phone: r['dataset'], r['confidence'] = 'phone', 'high'
    with open(os.path.join(out_dir, 'phone.csv'), 'w', encoding='utf-8', newline='') as f:
        w = csv.DictWriter(f, fieldnames=list(phone[0].keys()), lineterminator='\n')
        w.writeheader()
        w.writerows(phone)
    print(f"phone: {len(phone)} rows (not in the test, keep counted as compress); labels "
          + ", ".join(f"{k} {v}" for k, v in sorted(collections.Counter(r['label'] for r in phone).items()))
          + "; places " + ", ".join(f"{k} {v}" for k, v in collections.Counter(r['place'] for r in phone).most_common()))
    print(f"test: {len(rows)} rows (keep left out); labels "
          + ", ".join(f"{k} {v}" for k, v in sorted(collections.Counter(r['label'] for r in rows).items()))
          + f" -> {os.path.relpath(path, ROOT)}")


if __name__ == '__main__':
    main()
