import sys,os,glob,shutil; sys.path.insert(0,'/home/claude/exp/scripts'); from person import MW,objs; from ways import *
N=json.load(open(E+'new.json')); T={}
for l in open(E+'truth2.jsonl'): j=json.loads(l); T[j['n']]=j
by=collections.defaultdict(list)
for f in glob.glob('/tmp/claude-tool-results/*/mcp-Google_Drive-blob-*'): by[os.path.getsize(f)].append(f)
if 'copy' in sys.argv:
    k=0
    for x in N:
        if x['size'] in by: shutil.copy(by[x['size']][0],f"/home/claude/exp/pics2/{x['id']}.jpg"); k+=1
    print('files',k,'of',len(N)); sys.exit()
for x in N:
    r=rows[x['id']]; o=objs(r); x.update(p=T[x['n']]['person'],note=T[x['n']]['note'],face=r['faces'] not in('0',''),mw=any(MW.search(i) for i in o),cnt=r['mirage_people'] not in('0',''),ref=r['reference_photo'],label=r['label'],w=x['N']/sum(y['s']==x['s'] for y in N),mp=r['mirage_people'])
print(collections.Counter((x['s'],x['p']) for x in N))
for n,f in (('v3 today',lambda x:True),('check: face or man/woman',lambda x:x['face'] or x['mw']),('face only',lambda x:x['face'])):
    print(n,{p:(sum(f(x) for x in N if x['p']==p),sum(x['p']==p for x in N)) for p in('yes','part','no')})
print('real people missed by check:'); [print(' ',x['n'],x['note'],'mirage count',x['mp'],'label',x['label']) for x in N if x['p']=='yes' and not(x['face'] or x['mw'])]
print('not people, still People:'); [print(' ',x['n'],x['p'],x['note'],'face',x['face'],'mw',x['mw'],x['mp']) for x in N if x['p']!='yes' and (x['face'] or x['mw'])]
