# upright .view.jpg (long edge 2048), .prep.json, and .1600.jpg / .<GREETING_EDGE>.jpg for the text reader, as tools/dataset/prep.py does
import sys,os,json,glob
from PIL import Image, ImageOps
Image.MAX_IMAGE_PIXELS=None
P,W=sys.argv[1:3]; os.makedirs(W,exist_ok=True)
for p in glob.glob(P+'/*'):
    fid=os.path.basename(p).rsplit('.',1)[0]; b=os.path.join(W,fid)
    if os.path.exists(b+'.360.jpg'): continue
    im=ImageOps.exif_transpose(Image.open(p)).convert('RGB')
    json.dump({'w':im.width,'h':im.height},open(b+'.prep.json','w'))
    v=im.copy(); v.thumbnail((2048,2048),Image.Resampling.LANCZOS); v.save(b+'.view.jpg','JPEG',quality=95)
    o=v.copy(); o.thumbnail((1600,1600)); o.save(b+'.1600.jpg','JPEG',quality=92)
    o=v.copy(); o.thumbnail((360,360)); o.save(b+'.360.jpg','JPEG',quality=92)
