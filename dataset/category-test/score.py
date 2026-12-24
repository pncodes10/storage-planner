import sys; sys.path.insert(0,'/home/claude/exp/scripts'); from ways import *
ids=[f for k,f in order if k in truth and f in probe]; print('pictures with file and label',len(ids), collections.Counter(strata[f]['stratum'] for f in ids))
def ok(cat,t): return cat in t['cats']
for name,w in WAYS:
    good=0; wg=wt=0; pmiss=pfalse=0; wd=[];de=0; idm=0
    for f in ids:
        t=truth[K[f]]; p,d=probe[f],info(f); c=w(p,d,f); s=strata[f]['weight']; o=ok(c,t); good+=o; wg+=s*o; wt+=s
        if t['person']=='yes' and c!='people' and 'people' in t['cats'] and not o: pmiss+=1
        if c=='people' and t['person']=='no': pfalse+=1
        x=plan(c,d)
        if x: de+=1; wd.append((K[f],x,c,t['person'],rows[f]['label'],t['note'][:40]))
    print(f"{name:26s} right {good}/{len(ids)} = {100*good/len(ids):.0f}%  weighted {100*wg/wt:.1f}%  people missed {pmiss}  false people {pfalse}  deletes {de}")
    if '-v' in sys.argv: [print('     ',x) for x in wd]
if '-d' in sys.argv:
    for f in ids:
        t=truth[K[f]]; p,d=probe[f],info(f); cs=[w(p,d,f) for _,w in WAYS]
        if len(set(cs))>1 or not all(ok(c,t) for c in cs): print(K[f],strata[f]['stratum'],d['area'],t['cats'],t['person'],'|',cs,'|',t['note'][:45],'|',p['faces'],p['unsure'],d['ppl'],d['style'],p['good'])
