import re,csv,collections,hashlib
from zipfile import ZipFile
from pathlib import Path
import xml.etree.ElementTree as E
base=Path(__file__).resolve().parents[2]
out=base/'revision-2'
def txt(x):return ' '.join(''.join(x.itertext()).split())
with ZipFile(base/'Gutenberg-3207-original.epub') as z:
 files=sorted([f for f in z.namelist() if f.endswith('htm.xhtml')],key=lambda f:int(f.split('-')[-1].split('.')[0]))
 docs=[E.fromstring(re.sub(' xmlns="[^"]+"','',z.read(f).decode('utf8'))).find('body') for f in files]
s=' '.join(txt(x) for i,d in enumerate(docs[1:51],1) if i!=2 for x in d.iter() if x.tag in ['p','h2','h3','pre'])
def contexts(pat,n=32,limit=10):
 matches=list(re.finditer(r'\b(?:'+pat+r')\b',s,re.I))
 print(pat,len(matches))
 for m in matches[:limit]:print(s[m.start()-n:m.end()+n])
def rows(f):
 with (base/f).open(encoding='utf8') as file:return list(csv.reader(file,delimiter='\t'))[1:]
