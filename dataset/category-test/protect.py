import sys; sys.path.insert(0,'/home/claude/exp/scripts'); from ways import *
MW=re.compile(r'\b(man|woman|people|boy|girl|child|baby|kid|lady|men|women|bride|groom)\b')
objs=lambda r:[o.strip().replace('_',' ') for o in r['mirage_objects'].split(',') if o.strip()]
T={f:truth[k] for k,f in order if k in truth}
new={x['id']:x['n'] for x in json.load(open(E+'new.json'))}; t2={json.loads(l)['n']:json.loads(l) for l in open(E+'truth2.jsonl')}
for f,n in new.items(): T[f]=t2[n]
ch=[r for r in rows.values() if r['mirage_category']=='people' and r['faces'] in('0','') and not any(MW.search(o) for o in objs(r))]
c=collections.Counter((T[r['file_id']]['person'],r['mirage_people'] not in('0','')) for r in ch if r['file_id'] in T)
print('changed by the check',len(ch),'labelled',sum(c.values()),dict(c))
def dele(r,cat,protcat,count=True,refphoto=False):
    m=re.search(r'(20\d{6})',r['file_name']); a=365
    if m:
        try:a=(NOW-datetime.datetime.strptime(m.group(1),'%Y%m%d')).days
        except ValueError: pass
    pl=r['place']; drawn=r['mirage_style'] in('drawn','collage'); d=None
    if cat=='otp' and a>1: d='otp'
    elif cat=='payment' and a>90: d='pay'
    elif cat=='ticket' and a>180: d='ticket'
    elif cat=='greeting' and a>7 and pl.startswith('wa_'): d='greeting'
    elif cat=='graphic' and a>7 and pl in('wa_image','download','pictures'): d='meme'
    elif cat=='accidental' and r['mirage_sees']!='yes': d='accidental'
    elif r['reference_photo']=='yes' and a>60 and (not refphoto or cat in('photo','qr')): d='ref'
    if d and (cat=='id' or protcat and cat=='people' or count and r['mirage_people'] not in('0','') and not drawn): return None
    return d
def chk(r):
    c=r['mirage_category']
    if c=='people' and r['faces'] in('0','') and not any(MW.search(o) for o in objs(r)): return 'photo'
    return c
for n,g in (('today v2',lambda r:dele(r,r['category'],False)),('v3+People protected',lambda r:dele(r,r['mirage_category'],True)),('v3+check, People and count protected',lambda r:dele(r,chk(r),True)),('v3+check, only category protected',lambda r:dele(r,chk(r),True,False)),('v3+check+ref on photos',lambda r:dele(r,chk(r),True,True,True))):
    D=[r for r in rows.values() if g(r)]
    print(f"{n:40s} deletes {len(D)} right {sum(r['label']=='delete' for r in D)} | v3-People among them {sum(r['mirage_category']=='people' for r in D)} | changed 37 among them {sum(r in ch for r in D)} | labelled real people {[(T[r['file_id']]['note'],g(r)) for r in D if r['file_id'] in T and T[r['file_id']]['person']=='yes']}")
u=[(T[f]['note'],rows[f]['mirage_category']) for f in T if T[f]['person']=='yes' and chk(rows[f])!='people' and rows[f]['mirage_people'] in('0','')]
print('real people with no protection at all',u,'of',sum(t['person']=='yes' for t in T.values()))
