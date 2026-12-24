import sys; sys.path.insert(0,'/home/claude/exp/scripts'); from ways import *
MW=re.compile(r'\b(man|woman|people|boy|girl|child|baby|kid|lady|men|women|bride|groom)\b')
F2=collections.defaultdict(dict)
for l in open(E+'faces2.jsonl'): j=json.loads(l); F2[j['id']][j['edge']]=j['f']
objs=lambda r:[o.strip().replace('_',' ') for o in r['mirage_objects'].split(',') if o.strip()]
def best(f,e): 
    v=[x for x in F2[f].get(e,[]) if x[0]>=.7]; return max((x[1] for x in v),default=0)
ids=[f for k,f in order if k in truth and f in probe]
def sig(f): r=rows[f]; return dict(v3=v3(probe[f],info(f),f)=='people', mw=any(MW.search(o) for o in objs(r)), face=probe[f]['faces']>0, f640=best(f,640), f1280=best(f,1280), n=r['mirage_people'])
R={'v3 today':lambda s:s['v3'],'scan face':lambda s:s['face'],'face at 1280':lambda s:s['f1280']>0,'v3 and man/woman':lambda s:s['v3'] and s['mw'],
 'v3 and (face or man/woman)':lambda s:s['v3'] and (s['face'] or s['mw']),'v3 and (face1280>=2% or man/woman)':lambda s:s['v3'] and (s['f1280']>=.02 or s['mw']),'v3 and (face1280 or man/woman)':lambda s:s['v3'] and (s['f1280']>0 or s['mw'])}
G=collections.defaultdict(list); [G[truth[K[f]]['person']].append(f) for f in ids]; print({k:len(v) for k,v in G.items()})
for n,r in R.items(): print(f'{n:40s}',{k:sum(r(sig(f)) for f in v) for k,v in G.items()},'missed',[K[f] for f in G['yes'] if not r(sig(f))],'extra',[K[f] for f in G['part'] if r(sig(f))])
# those without a file: recorded words only
for k,f in order:
    if k in truth and f not in probe and truth[k]['person']!='no': print('nofile',k,truth[k]['person'],rows[f]['mirage_category'],[o for o in objs(rows[f]) if MW.search(o) or 'person' in o])
for f in G['yes']+G['part']:
    s=sig(f)
    if s['f1280'] and not s['face'] or s['face'] and not s['f1280']: print(K[f],truth[K[f]]['person'],s,F2[f])
# the other pictures (dataset v2): how many People have neither
c=collections.Counter()
for r in rows.values():
    if r['mirage_category']=='people': c[('face' if r['faces'] not in('0','') else 'noface','man/woman' if any(MW.search(o) for o in objs(r)) else 'person only', r['label'])]+=1
[print(k,v) for k,v in sorted(c.items())]
