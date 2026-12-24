# new pictures for the People check: every unseen picture v3 calls People with no face and only "person", and random ones of the other kinds
import sys; sys.path.insert(0,'/home/claude/exp/scripts'); from person import MW,objs; from ways import *
import random
seen={f for k,f in order if k in truth}
S=collections.defaultdict(list)
for f,r in rows.items():
    if r['mirage_category']!='people': continue
    fa=r['faces'] not in('0',''); mw=any(MW.search(o) for o in objs(r)); S[('face' if fa else 'noface')+('+mw' if mw else '+person')].append(f)
print({k:(len(v),sum(f in seen for f in v)) for k,v in S.items()})
rnd=random.Random(7); pick=[]
for k,n in (('noface+person',99),('noface+mw',99),('face+person',12),('face+mw',16)):
    v=sorted(f for f in S[k] if f not in seen); rnd.shuffle(v); pick+=[(f,k,len(S[k])) for f in v[:n]]
rnd.shuffle(pick); sizes={}
for g in glob.glob(R+'index/batch-*.csv'):
    for r in csv.DictReader(open(g)): sizes[r['file_id']]=int(r['size_bytes'] or 0)
json.dump([dict(n=201+i,id=f,s=k,N=N,size=sizes[f]) for i,(f,k,N) in enumerate(pick)],open(E+'new.json','w'))
print(len(pick)); print(' '.join(f"{201+i}:{f}" for i,(f,_,_) in enumerate(pick))); print(sum(sizes[f]<150000 for f,_,_ in pick),'small')
