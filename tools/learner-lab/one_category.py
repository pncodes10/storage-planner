#!/usr/bin/env python3
"""One category per picture (4.6), for training data exported by 4.6.1 or earlier: the same as core/OneCategory in the app.

Those rows have two categories, category (the app's own sorting) and mirage_category (Mirage's). Today a picture has one:
Mirage's, where People needs a face or a man, woman, child... by name, a photo with a face is People,
and a paper the app's own reader found around a code stays that paper. The tags that
follow from it change with it: id_document, date_in_picture, days_since_date_in_picture, scene=document.

usage: one_category.py FILE.csv [FILE.csv ...]     prints "<id> TAB <converted tags>" for each row (OneCategoryTest
                                                   compares that with what the app's own code gives)
"""
import csv, re, sys

NAMED_PERSON = re.compile(r'\b(man|woman|people|boy|girl|child|baby|kid|lady|men|women|bride|groom)\b', re.A)
PAPER = {'document', 'receipt', 'bill', 'ticket', 'id'}
FROM_TEXT = PAPER | {'payment', 'otp', 'chat', 'greeting'}


def convert(tags):
    """tags: a list of "id=value" words. Rows without mirage_category (not looked at, or exported by 4.6) are unchanged."""
    own = c = None
    face = named = False
    for t in tags:
        k, v = t.split('=', 1) if '=' in t else (t, '')
        if k == 'category': own = v
        elif k == 'mirage_category': c = v
        elif k == 'faces': face = v != '0'
        elif k == 'mirage_objects': named = named or bool(NAMED_PERSON.search(v.replace('_', ' ').lower()))
    if c is None: return tags
    if c == 'people' and not face and not named: c = 'photo'
    elif c == 'photo' and face: c = 'people'
    elif c == 'qr' and own in {'receipt', 'bill', 'payment', 'ticket', 'document'}: c = own
    is_id, paper, dated, scene = c == 'id' or own == 'id', c in PAPER, c in FROM_TEXT, False
    out = [] if own is not None else ['category=' + c]
    for t in tags:
        k = t.split('=', 1)[0]
        if k == 'mirage_category': continue
        if k == 'category': t = 'category=' + c
        elif k == 'id_document' and is_id: t = 'id_document=yes'
        elif k == 'date_in_picture' and not dated: t = 'date_in_picture=no'
        elif k == 'days_since_date_in_picture' and not dated: continue
        elif k == 'scene':
            if not paper and t == 'scene=document': continue
            if paper: t = 'scene=document'
            scene = True
        out.append(t)
    if paper and not scene: out.append('scene=document')
    return out


if __name__ == '__main__':
    for p in sys.argv[1:]:
        for r in csv.DictReader(open(p, encoding='utf-8')):
            print(r['id'] + '\t' + ' '.join(convert(r['tags'].split())))
