import sys; sys.path.insert(0,'/home/claude/exp/scripts'); from phone import *
import re
MW=re.compile(r'\b(man|woman|people|boy|girl|child|baby|kid|lady|men|women|bride|groom)\b'); PW=re.compile(r'\bperson\b'); HW=re.compile(r'\b(hand|hands|finger|fingers|arm|arms)\b')
c=collections.defaultdict(collections.Counter); ex=collections.Counter()
for x in rows:
    t=T(x); o=[i.replace('_',' ') for i in t['mirage_objects']]
    face=g(t,'faces','0') not in('0','?','none'); 
    k='face found' if face else 'man/woman named, no face' if any(MW.search(i) for i in o) else 'only person or hand' if any(PW.search(i) or HW.search(i) for i in o) else 'nobody'
    c[(k,g(t,'mirage_category')=='people')][x['label']]+=1; ex[g(t,'faces','-')]+=1
for k,v in sorted(c.items()): print(k,dict(v))
print(ex); print(collections.Counter(o for x in rows for o in T(x)['mirage_objects'] if HW.search(o.replace('_',' ')) or 'face' in o or 'beard' in o))
