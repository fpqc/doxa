from pathlib import Path
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED, ZIP_STORED
import re,csv,collections,json,sys,hashlib,html,xml.etree.ElementTree as ET
src=Path(__file__).resolve().parent
out=src.parent
base=out.parent
r2=base/'revision-2'
tmp=base.parent/'build/leviathan6final'
tmp.mkdir(parents=True,exist_ok=True)
def readrows(p):
 with open(p,encoding='utf8') as fh:return list(csv.reader(fh,delimiter='\t'))[1:]
def norm(s):return ' '.join(s.split())
def text(x):return norm(' '.join(x.itertext()))
def tag(x):return x.tag.split('}')[-1]
def digest(p):return hashlib.sha256(p.read_bytes()).hexdigest()
g=base/'Gutenberg-3207-original.epub'
e=r2/'Leviathan-r2.epub'
assert digest(g)=='a6ccaf6bea85d46d118a5e05b0b741746027b42ec1d8c703286cecde920fa219'
assert digest(e)=='6f2bbe15ae3267e4e88291e08d99ace49a383dac951a070279d628ae129d55c0'
with ZipFile(e) as z:data={f:z.read(f).decode() for f in z.namelist()}
et={f[:-6]:ET.fromstring(t) for f,t in data.items() if f.endswith('.xhtml')}
order=[x.get('idref') for x in ET.fromstring(data['book.opf']).findall('.//{*}itemref') if x.get('idref') not in ('notes','contents')]
def walk(x):
 if tag(x) in ('h1','h2','p','li','blockquote') or x.get('class')=='taxonomy' or tag(x)=='footer' and not len(x):yield x
 else:
  for y in x:yield from walk(y)
nodes={(k,n):x for k in order for n,x in enumerate(walk(et[k].find('{*}body')),1)}
blocks={loc:text(x) for loc,x in nodes.items()}
orig=blocks.copy()
for k,n,j,rule,a,b,pos in reversed(readrows(r2/'replay.tsv')):
 loc=k,int(n);i=int(pos);s=orig[loc];assert s[i:i+len(b)]==b,(loc,a,b,s[:50])
 orig[loc]=s[:i]+a+s[i+len(b):]
assert len(blocks)==2082
with ZipFile(g) as z:
 files=sorted([f for f in z.namelist() if f.endswith('htm.xhtml')],key=lambda f:int(f.split('-')[-1].split('.')[0]))
 docs=[ET.fromstring(z.read(f)).find('{*}body') for f in files]
 source=norm(' '.join(''.join(x.itertext()) for i,d in enumerate(docs[1:51],1) if i!=2 for x in d.iter() if tag(x) in ['p','h2','h3','pre']))
 assert source==' '.join(v for (k,n),v in orig.items() if k!='title')
S='\n'.join(blocks.values())
def ctx(p,n=29,lim=20):
 ms=list(re.finditer(p,S,re.I));print(p,len(ms))
 for m in ms[:lim]:print(S[m.start()-n:m.end()+n].replace('\n','/'))

second=blocks
r3=base/'revision-3'
e=r3/'Leviathan-r3.epub'
assert digest(e)=='a3f7df49f50618037f6c0654924655a068970998f8fb424694cb7646befaa180'
with ZipFile(e) as z:data={f:z.read(f).decode() for f in z.namelist()}
et={f[:-6]:ET.fromstring(t) for f,t in data.items() if f.endswith('.xhtml')}
nodes={(k,int(x.get('id')[1:])):x for k in order for x in et[k].iter() if re.fullmatch('b[0-9]+',x.get('id',''))}
def bodytext(x):return norm(''.join(x.itertext()))
blocks={loc:(text if tag(x) in ('section','blockquote') else bodytext)(x) for loc,x in nodes.items()}
assert list(blocks)==list(second)
S='\n'.join(blocks.values())

ns='{http://www.w3.org/1999/xhtml}'
def spoken(x):
 val=x.text or ''
 for y in x:
  w=spoken(y)
  if tag(y)=='q':w='“'+w+'”'
  val+=w+(y.tail or '')
 return val
def extract(x):
 if tag(x) in ('section','blockquote'):return text(x) if x.get('class')!='passage' else norm(' '.join(spoken(y) for y in x))
 return norm(spoken(x))
from difflib import SequenceMatcher
from collections import Counter,defaultdict
def write(path,cols,items):
 with (out/path).open('w',encoding='utf8',newline='') as f:
  w=csv.writer(f,delimiter='\t',lineterminator='\n');w.writerow(cols.split());w.writerows(items)
def lexical(s):return re.findall(r'\w+',s.lower())
third=blocks
r4=base/'revision-4'
e=r4/'Leviathan-r4.epub'
assert digest(e)=='84cdc7ea0c83862835e575df9af6e8b715a5102ce8823b3cc63f8359a87557d6'
with ZipFile(e) as z:data={f:z.read(f).decode() for f in z.namelist()}
et={f[:-6]:ET.fromstring(t) for f,t in data.items() if f.endswith('.xhtml')}
nodes={(k,int(x.get('id')[1:])):x for k in order for x in et[k].iter() if re.fullmatch('b[0-9]+',x.get('id',''))}
blocks={loc:extract(x) for loc,x in nodes.items()}
assert list(blocks)==list(third)

fourth=blocks
e=base/'revision-5-reviewed/Leviathan-r5.epub'
assert digest(e)=='abfe80303f9d8e3ab50fd8ea82031910c33ee07d66c8880a151e233d0a21725c'
with ZipFile(e) as z:data={f:z.read(f).decode() for f in z.namelist()}
et={f[:-6]:ET.fromstring(t) for f,t in data.items() if f.endswith('.xhtml')}
nodes={(k,int(x.get('id')[1:])):x for k in order for x in et[k].iter() if re.fullmatch('b[0-9]+',x.get('id',''))}
headers={('ch15',7),('ch19',25),('ch22',19),('ch42',103)}
def canonical(root,loc):
 t=extract(root.find(".//*[@id='b%d']"%loc[1]))
 if loc in headers:t+=' '+extract(root.find(".//*[@id='continuation%d']"%loc[1]))
 return t
blocks={loc:canonical(et[loc[0]],loc) for loc in nodes}
assert list(blocks)==list(orig)
