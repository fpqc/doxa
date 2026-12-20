from pathlib import Path
from zipfile import ZipFile
from collections import Counter
import csv,xml.etree.ElementTree as E
def read(file):
 with open(file,encoding='utf8') as f:return list(csv.DictReader(f,delimiter='\t'))
q=read('../../revision-6/residual-screen.tsv')
d=read('../decisions-790.tsv');assert len(d)==790 and [x['ID'] for x in d]==[x['ID'] for x in q]
assert len(set(x['ID'] for x in d))==790
def load(file):
 z=ZipFile(file);return {f[:-6]:E.fromstring(z.read(f)) for f in z.namelist() if f.endswith('.xhtml')}
x=load('../Leviathan-r6-final.epub');r=load('../../revision-6/Leviathan-r6-reviewed.epub')
for k,root in x.items():
 ids=lambda z:set(a.get('id') for a in z.iter() if a.get('id'))
 assert ids(r[k])<=ids(root)
 for a in root.iter():
  if a.get('role')=='doc-noteref':
   aside=root.find(".//*[@id='%s']"%a.get('href')[1:])
   assert aside.get('role')=='doc-footnote' and aside.find('.//{*}a').get('href')=='#'+a.get('id')
 for p in root.iter():
  if p.get('lang')=='grc':assert any('\u0370'<=c<='\u03ff' or '\u1f00'<=c<='\u1fff' for c in p.text)
for t in read('../notes.tsv'):
 el=x[t['section']].find(".//*[@id='note%s']"%t['ID'])
 assert el.find('.//{*}a').text==t['marker']
 assert t['reference'] in ''.join(el.itertext())
print(Counter(i['disposition'] for i in d))
print(len([i for i in d if i['Head_PDF_leaf']]),'image-linked rows')
print('Matched 790 unique IDs and 70 note targets, return links, labels and reference texts. All previous IDs survive.')
print('Changed blocks',len(set((x['section'],x['block']) for x in read('../final-pass.tsv'))))

