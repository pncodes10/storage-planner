import csv,glob,random,json
R='/home/claude/storage-planner/dataset/v2/'
rows=[r for f in sorted(glob.glob(R+'batches/*.csv')) for r in csv.DictReader(open(f))]
idx={}
for f in sorted(glob.glob(R+'index/batch-*.csv')):
    for r in csv.DictReader(open(f)): idx[r['file_id']]=r
SEEN=''  # one picture was left out here: its answers had been seen before labelling
S={'differ':[],'texty':[],'plain':[]}
for r in rows:
    if r['file_id']==SEEN: continue
    a,b=r['category'],r['mirage_category']
    k='differ' if a!=b else 'plain' if a in('photo','people') else 'texty'
    S[k].append(r['file_id'])
rnd=random.Random(26)
pick=[]
print({k:len(v) for k,v in S.items()})
for k,n in(('differ',999),('texty',40),('plain',80)):
    v=sorted(S[k]); rnd.shuffle(v); pick+=[(x,k,len(S[k])/min(n,len(S[k]))) for x in v[:n]]
rnd.shuffle(pick)
json.dump({p[0]:{'stratum':p[1],'weight':p[2]} for p in pick},open('out/strata.json','w'))
with open('out/order.csv','w') as f:
    w=csv.writer(f); w.writerow(['k','file_id','file_name','size'])
    for i,p in enumerate(pick,1): w.writerow([i,p[0],idx[p[0]]['file_name'],idx[p[0]]['size_bytes']])
print(len(pick)); print(rows[0]['size_kb'])
