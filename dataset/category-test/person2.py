import sys; sys.path.insert(0,'/home/claude/exp/scripts'); from ways import *
MW=re.compile(r'\b(man|woman|people|boy|girl|child|baby|kid|lady|men|women|bride|groom)\b')
objs=lambda r:[o.strip().replace('_',' ') for o in r['mirage_objects'].split(',') if o.strip()]
def real(f): return probe[f]['faces']>0 or any(MW.search(o) for o in objs(rows[f]))
def new(p,d,f):
    c=v3(p,d,f)
    if c=='people' and not real(f): c=drop(p['v2'],p,d); c='photo' if c in('people','accidental') and d['sees'] else c
    return c
if __name__=='__main__':
    ids=[f for k,f in order if k in truth and f in probe]
    for n,w in(('v3',v3),('v3 + real person',new)):
        ok=sum(w(probe[f],info(f),f) in truth[K[f]]['cats'] for f in ids); wg=sum(strata[f]['weight']*(w(probe[f],info(f),f) in truth[K[f]]['cats']) for f in ids)/sum(strata[f]['weight'] for f in ids)
        print(n,ok,len(ids),round(100*wg,1))
    ch=[(K[f],truth[K[f]]['person'],truth[K[f]]['cats'],new(probe[f],info(f),f),truth[K[f]]['note'][:36]) for f in ids if new(probe[f],info(f),f)!=v3(probe[f],info(f),f)]
    print(len(ch)); [print(x) for x in ch]
