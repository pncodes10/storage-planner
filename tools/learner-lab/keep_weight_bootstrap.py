#!/usr/bin/env python3
"""Paired bootstrap for test A of keep_weight_experiment.py: is the cost gap between kept weights on your 333 test labels
bigger than noise? usage: python3 tools/learner-lab/keep_weight_bootstrap.py"""
import sys, random, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import keep_weight_experiment as K, train_dataset_model as T
from multiprocessing import Pool
tr=K.rows_of(K.TRAIN); te=K.rows_of([K.TEST],owner_all=True)
def per(kw):
    w,b,temp,l2=K.fit(tr,kw); out=[]
    for r in te:
        p=T.softmax(T.logits(w,b,r['x']),temp); s=max(range(3),key=lambda k:p[k])
        c=3 if (s==0 and r['y']!=0) else (1 if s!=r['y'] else 0)
        g=c if max(p)>0.9 else 0
        out.append((c,g,max(p)>0.9 and s==0 and r['y']!=0))
    return out
if __name__ != "__main__": raise SystemExit
with Pool(3) as p: R=p.map(per,K.KEEP_WEIGHTS)
rnd=random.Random(1); n=len(te)
for j in (1,2):
  for key in (0,1):
    d=[sum(R[j][i][key]-R[0][i][key] for i in range(n))]
    bs=[]
    for _ in range(2000):
        ix=[rnd.randrange(n) for _ in range(n)]; bs.append(sum(R[j][i][key]-R[0][i][key] for i in ix))
    bs.sort(); print(f"{K.KEEP_WEIGHTS[j]}x-1x {'cost' if key==0 else 'gate cost'}: {d[0]:+d}, 95% interval {bs[50]:+d}..{bs[1949]:+d}")
