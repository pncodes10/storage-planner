# The 333 labels (phone tags, real Tesseract + Mirage): what each way does to the plan's deletes
import csv,collections,sys
rows=list(csv.DictReader(open('/home/claude/storage-planner/dataset/train/test.csv')))
def T(x):
    t=collections.defaultdict(list)
    for z in x['tags'].split(' '):
        a,_,b=z.partition('='); t[a].append(b)
    return t
g=lambda t,k,d='?':(t[k] or [d])[0]
low=lambda s:int(s.split('-')[0]) if s!='?' else 0
TK=('bill','receipt','payment','ticket')
def cat(way,t):
    a,b=g(t,'category'),g(t,'mirage_category')
    if b=='?': return a
    drawn=g(t,'mirage_style') in('drawn','collage')
    if way=='v2': return a
    if way=='v3': return b
    if way=='order':
        if 'id' in(a,b): return 'id'
        if 'people' in(a,b) and not drawn: return 'people'
        for c in TK:
            if c in(a,b): return c
        return b
    if way=='people': return 'people' if g(t,'mirage_people','0')!='0' and not drawn and a in('photo','accidental') else a
def plan(x,t,c,protect,age=None):
    a=low(g(t,'age_days')) if age is None else age; ar=x['place']; d=None
    if c=='otp' and a>1: d='one-time code'
    elif c=='payment' and a>90: d='payment'
    elif c=='greeting' and a>7 and ar.startswith('wa_'): d='greeting'
    elif c=='graphic' and a>7 and ar in('wa_image','download','pictures'): d='meme'
    elif c=='accidental' and g(t,'mirage_sees')=='no' and g(t,'mirage_style')!='?': d='accidental'
    elif g(t,'reference_photo')=='yes' and a>60: d='reference'
    drawn=g(t,'mirage_style') in('drawn','collage')
    if d and (c=='id' or g(t,'mirage_people','0')!='0' and not drawn or protect and c=='people'): return None
    return d
if __name__=='__main__':
  for real in(True,False):
    print('ages as on the phone that day' if real else 'every picture 1 year old')
    for w in('v2','v3','order','people'):
      for pr in(False,True):
        D=[(x['n'],x['label'],plan(x,T(x),cat(w,T(x)),pr,None if real else 365),cat(w,T(x))) for x in rows]; D=[d for d in D if d[2]]
        tot=sum(r['label']=='delete' for r in rows)
        print(f"  {w:7s} people-protected-by-category={pr!s:5}: deletes {len(D)}, right {sum(d[1]=='delete' for d in D)}, wrong {sum(d[1]!='delete' for d in D)}, missed {tot-sum(d[1]=='delete' for d in D)}; people deleted {sum(d[3]=='people' for d in D)}; by {dict(collections.Counter((d[2],d[1]) for d in D))}")
