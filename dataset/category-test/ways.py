import json,csv,glob,re,datetime,collections
R='/home/claude/storage-planner/dataset/v2/'; E='/home/claude/exp/out/'
rows={r['file_id']:r for f in sorted(glob.glob(R+'batches/*.csv')) for r in csv.DictReader(open(f))}
order=[(int(r['k']),r['file_id']) for r in csv.DictReader(open(E+'order.csv'))]
K=dict((f,k) for k,f in order); truth={}
for l in open(E+'truth.jsonl'):
    j=json.loads(l); truth[j['k']]=j
probe={}
for f in glob.glob(E+'probe?.jsonl'):
    for l in open(f): j=json.loads(l); probe[j['id']]=j
names={l.split('\t')[0]:l.split('\t')[1].split('/')[-1] for l in open(E+'list.tsv')}
strata=json.load(open(E+'strata.json'))
TEXT={'id','payment','otp','ticket','receipt','bill','greeting','chat'}
NOW=datetime.datetime(2026,12,24)
def info(fid):
    p,r=probe[fid],rows[fid]; d={}
    d['area']=p['area']; d['ppl']=r['mirage_people'] not in('0',''); d['style']=r['mirage_style']; d['sees']=r['mirage_sees']=='yes'; d['ref']=r['reference_photo']=='yes'
    d['drawn']=d['style'] in('drawn','collage'); m=re.search(r'(20\d{6})',names[fid]); d['age']=(NOW-datetime.datetime.strptime(m.group(1),'%Y%m%d')).days if m else 0
    d['rec']=r['mirage_category']; d['saved']=d['area'] in('wa_image','pictures','download')
    return d
def drop(cat,p,d): return 'photo' if cat=='people' and not d['ppl'] and p['unsure']>=p['faces']>0 else cat
def look(cat,p,d,meme=True):
    # Mirage's corrections to a sorted picture
    if cat=='accidental' and d['sees']: cat=drop(p['noacc'],p,d)
    if cat=='photo' and d['ppl']: cat='people'
    if meme and d['saved'] and p['tkind'] is None and d['style']=='drawn' and cat not in('id','qr') and cat not in TEXT: cat='graphic'
    return cat
def v2(p,d): return drop(p['v2'],p,d)
def v3(p,d,fid):
    if rows[fid]['place']==d['area']: return d['rec']
    c=look(drop(p['v2blind'],p,d),p,d,False)
    if p['read'] and (d['rec'] in TEXT or d['rec']=='document'): c=d['rec']
    return c
def order4(p,d,fid):
    a,b=v2(p,d),v3(p,d,fid)
    for c in('id',):
        if c in(a,b): return c
    if 'people' in(a,b) and not d['drawn']: return 'people'
    for c in('bill','receipt','payment','ticket'):
        if c in(a,b): return c
    return b
def one(p,d,fid): return look(v2(p,d),p,d)
def one_nomeme(p,d,fid): return look(v2(p,d),p,d,False)
def ppl_only(p,d,fid):
    c=v2(p,d); return 'people' if c in('photo','accidental') and d['ppl'] and not d['drawn'] else c
WAYS=[('v2 alone (today)',lambda p,d,f:v2(p,d)),('v3 alone',v3),('four-step order',order4),('one sorter',one),('one sorter, no meme step',one_nomeme),('v2 + people only',ppl_only)]
def plan(cat,d):
    a=d['age']; de=None
    if cat=='otp' and a>1: de='one-time code'
    elif cat=='payment' and a>90: de='old payment'
    elif cat=='ticket' and a>180: de='old ticket'
    elif cat=='greeting' and a>7 and d['area']=='wa_image': de='greeting'
    elif cat=='graphic' and a>7 and d['saved']: de='meme or forward'
    elif cat=='accidental' and not d['sees']: de='accidental'
    elif d['ref'] and a>60: de='reference photo'
    if de and (cat=='id' or d['ppl'] and not d['drawn']): return None
    return de
