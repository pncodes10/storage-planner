# the trained model with today's two categories, v3 only, or v2 only (same training as kw.py, equal weights)
import sys,os,statistics as S,random
from multiprocessing import Pool
LL='/home/claude/storage-planner/tools/learner-lab'; sys.path.insert(0,LL); sys.path.insert(0,'/home/claude/exp/lab')
import kw as K, train_dataset_model as T
D='/home/claude/storage-planner/dataset/train/'; TR=[D+f for f in('v1.csv','v2.csv','phone.csv')]; TE=D+'test.csv'
def conv(x,way):
    if way=='both': return x
    a=[t for t in x if t.startswith('category=')]; b=[t for t in x if t.startswith('mirage_category=')]
    r=[t for t in x if not t.startswith(('category=','mirage_category='))]
    return r+(a if way=='v2' or not b else ['category='+b[0].split('=',1)[1]])
def rows(p,way,own=False):
    r=K.rows_of(p,own)
    for z in r: z['x']=conv(z['x'],way)
    return r
def job(a):
    kind,seed,way=a
    if kind=='own': return a,K.score(K.fit(rows(TR,way),1.0),rows([TE],way,True))
    pool=rows(TR,way)+rows([TE],way,True); i=list(range(len(pool))); random.Random(seed).shuffle(i); c=int(.8*len(pool))
    return a,K.score(K.fit([pool[j] for j in i[:c]],1.0),[pool[j] for j in i[c:]])
if __name__=='__main__':
    seeds=int(sys.argv[1]); jobs=[('own',0,w) for w in('both','v3','v2')]+[('split',s,w) for s in range(seeds) for w in('both','v3','v2')]
    with Pool(4) as p: R=p.map(job,jobs,chunksize=1)
    for w in('both','v3','v2'):
        o=[r for a,r in R if a[0]=='own' and a[2]==w][0]; sp=[r for a,r in R if a[0]=='split' and a[2]==w]
        print(w,'| own 333: acc %.1f%% wrong_del %d missed %d'%(100*o['acc'],o['wrong_del'],o['missed_del']),'gate',o['gate'],'| splits acc %.1f%% wrong_del %.1f missed %.1f'%(100*S.mean(r['acc'] for r in sp),S.mean(r['wrong_del'] for r in sp),S.mean(r['missed_del'] for r in sp)))
    b=[r['acc'] for a,r in R if a[0]=='split' and a[2]=='both'];v=[r['acc'] for a,r in R if a[0]=='split' and a[2]=='v3']; d=[y-x for x,y in zip(b,v)]
    print('v3 minus both, per split: %.2f points, se %.2f'%(100*S.mean(d),100*S.stdev(d)/len(d)**.5))
