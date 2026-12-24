import sys; sys.path.insert(0,'/home/claude/exp/scripts'); from ways import *
P=re.compile(r'\b(man|woman|person|people|boy|girl|child|baby|kid|lady|men|women|bride|groom)\b')
B=re.compile(r'\b(face|hand|hands|finger|fingers|arm|arms|leg|legs|foot|feet|beard|mustache|moustache|hair|eye|eyes|head|ear|nose|mouth|neck|smile|thumb|palm|fist)\b')
def objs(r): return [o.strip().replace('_',' ') for o in r['mirage_objects'].split(',') if o.strip()]
c=collections.Counter(); 
for r in rows.values():
    for o in objs(r):
        if B.search(o): c[o]+=1
print('body words in the 1,000:',c.most_common(40))
x=collections.Counter()
for r in rows.values():
    o=objs(r); x[(r['mirage_category']=='people', r['mirage_people'] not in('0',''), any(P.search(i) for i in o), any(B.search(i) for i in o), r['faces'] not in('0',''))]+=1
print('v3people, mpeople>0, personword, bodyword, facefinder'); [print(k,v) for k,v in sorted(x.items())]
print()
for k,f in order:
    if k in truth and rows[f]['mirage_category']=='people' or k in truth and truth[k]['person']!='no':
        t=truth[k]; r=rows[f]; o=objs(r); pr=probe.get(f)
        print(k,t['person'],t['note'][:40],'|v3',r['mirage_category'],'|n',r['mirage_people'],'|',[i for i in o if P.search(i) or B.search(i)],'| faces', (pr['faces'],pr['unsure']) if pr else r['faces'])
