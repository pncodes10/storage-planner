import csv, sys, math, random, collections
rows = list(csv.DictReader(open(sys.argv[1])))
A = ['keep','compress','delete']
print("rows", len(rows))
c = collections.Counter(r['label'] for r in rows); print("labels", dict(c))
print("rules", dict(collections.Counter(r['rules_action'] for r in rows)))
print("places", dict(collections.Counter(r['place'] for r in rows)))
agree = sum(r['label']==r['rules_action'] for r in rows); print("rules agree with you: %d/%d = %.1f%%" % (agree,len(rows),100*agree/len(rows)))
cm = collections.Counter((r['label'], r['rules_action']) for r in rows)
print("you \\ rules   keep compress delete")
for y in A: print("  %-9s %5d %7d %6d" % (y, cm[(y,'keep')], cm[(y,'compress')], cm[(y,'delete')]))
print("by place: n, your labels (k/c/d), rules agree")
for p in sorted(set(r['place'] for r in rows)):
    rs=[r for r in rows if r['place']==p]; cc=collections.Counter(r['label'] for r in rs)
    print("  %-11s %4d  %3d/%3d/%3d  rules %.0f%%" % (p,len(rs),cc['keep'],cc['compress'],cc['delete'],100*sum(r['label']==r['rules_action'] for r in rs)/len(rs)))
print("by rules reason: n, your labels k/c/d")
for rs_, n in collections.Counter(r['rules_reason'] or '(none: keep)' for r in rows).most_common():
    sub=[r for r in rows if (r['rules_reason'] or '(none: keep)')==rs_]; cc=collections.Counter(r['label'] for r in sub)
    print("  %-40s %4d  %3d/%3d/%3d" % (rs_[:40], n, cc['keep'],cc['compress'],cc['delete']))

X = [r['tags'].split() for r in rows]; Y=[A.index(r['label']) for r in rows]
def train(xs, ys, epochs=30, rate=0.2, l2=0.002, seed=42):
    w={}; b=[0.0]*3; idx=list(range(len(xs))); rnd=random.Random(seed)
    for e in range(epochs):
        rnd.shuffle(idx); lr=rate/(1+0.1*e)
        for i in idx:
            p=prob(w,b,xs[i])
            for k in range(3):
                g=p[k]-(1 if k==ys[i] else 0); b[k]-=lr*g
                for t in xs[i]:
                    v=w.setdefault(t,[0.0]*3); v[k]-=lr*(g+l2*v[k])
    return w,b
def prob(w,b,x):
    z=b[:]
    for t in x:
        v=w.get(t)
        if v: z=[z[k]+v[k] for k in range(3)]
    m=max(z); e=[math.exp(q-m) for q in z]; s=sum(e); return [q/s for q in e]

# 5-fold cross validation, 4 repeats
res=[]  # (true, pred, conf, rules, place)
for rep in range(4):
    order=list(range(len(rows))); random.Random(100+rep).shuffle(order)
    for f in range(5):
        test=set(order[f::5]); tr=[i for i in order if i not in test]
        w,b=train([X[i] for i in tr],[Y[i] for i in tr])
        for i in test:
            p=prob(w,b,X[i]); g=max(range(3),key=lambda k:p[k])
            res.append((Y[i],g,p[g],A.index(rows[i]['rules_action']),rows[i]['place']))
n=len(res)
print("\n== model, 5-fold cross-validation x4 (each picture predicted without having seen its own label)")
print("model agrees with you: %.1f%%   rules: %.1f%%   always-'%s': %.1f%%" % (100*sum(t==g for t,g,*_ in res)/n, 100*sum(t==r for t,_,_,r,_ in res)/n, A[c.most_common(1)[0][0]=='keep' and 0 or A.index(c.most_common(1)[0][0])], 100*c.most_common(1)[0][1]/len(rows)))
cm=collections.Counter((t,g) for t,g,*_ in res)
print("you \\ model   keep compress delete")
for y in range(3): print("  %-9s %5d %7d %6d" % (A[y], cm[(y,0)], cm[(y,1)], cm[(y,2)]))
print("confidence: use model when >= t else rules")
for t in [0.5,0.6,0.7,0.8,0.9]:
    cov=[x for x in res if x[2]>=t]
    hyb=sum((x[1] if x[2]>=t else x[3])==x[0] for x in res)
    print("  %.1f covers %5.1f%%, model right %5.1f%%, combined %5.1f%%" % (t,100*len(cov)/n,100*sum(x[0]==x[1] for x in cov)/max(1,len(cov)),100*hyb/n))
print("calibration")
for lo,hi in [(0.33,0.5),(0.5,0.7),(0.7,0.9),(0.9,1.01)]:
    b_=[x for x in res if lo<=x[2]<hi]
    if b_: print("  says %.2f-%.2f: %4d, right %.0f%%" % (lo,min(hi,1),len(b_),100*sum(x[0]==x[1] for x in b_)/len(b_)))
print("by place: model / rules")
for p in sorted(set(x[4] for x in res)):
    b_=[x for x in res if x[4]==p]; print("  %-11s model %.0f%%  rules %.0f%%" % (p,100*sum(x[0]==x[1] for x in b_)/len(b_),100*sum(x[0]==x[3] for x in b_)/len(b_)))
print("learning curve (train on N, test on rest, 10 splits)")
for N in [50,100,150,200,270]:
    acc=[]
    for s in range(10):
        o=list(range(len(rows))); random.Random(s).shuffle(o); tr,te=o[:N],o[N:]
        if not te: continue
        w,b=train([X[i] for i in tr],[Y[i] for i in tr])
        acc.append(sum(max(range(3),key=lambda k:prob(w,b,X[i])[k])==Y[i] for i in te)/len(te))
    print("  %d: %.1f%%" % (N,100*sum(acc)/len(acc)))
w,b=train(X,Y)
print("\n== strongest tags (trained on all)")
for k in range(3):
    sc=sorted(w.items(), key=lambda kv: -(kv[1][k]-(sum(kv[1])-kv[1][k])/2))[:10]
    print(" ",A[k]+":", ", ".join("%s (%.1f)"%(t,v[k]-(sum(v)-v[k])/2) for t,v in sc))
