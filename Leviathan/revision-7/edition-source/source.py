from pathlib import Path
import re,csv,json,hashlib,collections,xml.etree.ElementTree as ET
from zipfile import ZipFile,ZipInfo,ZIP_DEFLATED,ZIP_STORED
src=Path(__file__).resolve().parent
out=src.parent;base=out.parent/'provenance';wit=base/'revision-6/edition-source';tmp=base.parent.parent/'build/leviathan7'
prev=base/'revision-6-final/Leviathan-r6-final.epub'
def sha(p):return hashlib.sha256(p.read_bytes()).hexdigest()
assert sha(prev)=='8e3650a22fb1297cebd3841805415b937cacb01f93b35bb451ca57abcdc959e8'
with ZipFile(prev) as z:data={f:z.read(f).decode() for f in z.namelist()}
et={f[:-6]:ET.fromstring(s) for f,s in data.items() if f.endswith('.xhtml')}
def tag(x):return x.tag.split('}')[-1]
def spoken(x):
 v=x.text or ''
 for y in x:
  t=spoken(y)
  v+=('“'+t+'”' if tag(y)=='q' else t)+(y.tail or '')
 return v
def corpus(roots):
 return {(k,x.get('id')):' '.join(spoken(x).split()) for k,r in roots.items() for x in r.iter() if re.fullmatch(r'(b|rest|continuation)\d+',x.get('id',''))}
B=corpus(et)
def write(f,fields,rows):
 with (out/f).open('w',encoding='utf8',newline='') as a:
  w=csv.writer(a,delimiter='\t',lineterminator='\n');w.writerow(fields.split());w.writerows(rows)


