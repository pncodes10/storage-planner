import sys; sys.path.insert(0,'/home/claude/exp/lab')
from model_ways import *
def j(a):
    w,l2=a; tr=rows(TR,w); X=[r['x'] for r in tr];Y=[r['y'] for r in tr];W=[r['w'] for r in tr]; G=[' '.join(sorted(t for t in x if not t.startswith('mirage_'))) for x in X]
    cv=T.cross_validated(X,Y,W,G,l2); t=min(T.TEMPS,key=lambda t:T.nll(cv,t)); a_,b_=T.train(X,Y,W,l2); s=K.score((a_,b_,t,l2),rows([TE],w,True)); return w,l2,round(T.nll(cv,t),4),round(t,1),round(100*s['acc'],1),s['wrong_del'],s['missed_del'],s['gate']
if __name__=='__main__':
    with Pool(4) as p:
        for r in p.map(j,[(w,l) for l in T.L2S for w in('both','v3')],chunksize=1): print(r)
