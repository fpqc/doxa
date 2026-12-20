from edit7 import *
import sys,difflib,copy
sys.path.insert(0,str(prev.parent/'edition-source'))
import corpus as legacy
book=out/'Leviathan-r7.epub'
def read(f):
 with (out/f).open(encoding='utf8',newline='') as h:return list(csv.DictReader(h,delimiter='\t'))
with ZipFile(book) as z:
 assert not z.testzip() and z.namelist()[0]=='mimetype' and z.getinfo('mimetype').compress_type==0
 roots={f[:-6]:ET.fromstring(z.read(f)) for f in z.namelist() if f.endswith('.xhtml')}
 for f in ['doxa-tan.png','CormorantSC-SemiBold.ttf']:assert z.read(f)==(src/f).read_bytes()
 for f,s in [('cover.png','cover-preview.png'),('frontispiece.png','British-Museum-1651.png')]:assert z.read(f)==(src/s).read_bytes()
 assert not any(f.endswith('.svg') for f in z.namelist())
 for f in ('doxa.png','reading.png'):
  assert z.read(f)==(src/f).read_bytes() and z.read(f)[25]==6
 assert roots['flyleaf'].find('.//{*}img').get('src')=='reading.png'
 assert roots['end'].find('.//{*}img').get('width')=='300'
 op=ET.fromstring(z.read('book.opf'))
 assert [x.get('idref') for x in op.findall('.//{*}itemref')][:4]==['jacket','flyleaf','frontispiece','title']
 assert [e.get('idref') for e in op.findall('.//{*}itemref')].count('end')==1
 assert [x.get('idref') for x in op.findall('.//{*}itemref')][-1]=='end'
 assert set(z.namelist())=={'mimetype','META-INF/container.xml','book.opf'}|{x.get('href') for x in op.findall('.//{*}item')}
 files=set(z.namelist())
ids=lambda root:[x.get('id') for x in root.iter() if x.get('id')]
count=collections.Counter();external=[]
for k,r in roots.items():
 u=ids(r);assert len(u)==len(set(u))
 if k in et:assert set(ids(et[k]))<=set(u)
 for x in r.iter():
  count[tag(x)]+=1
  if x.get('aria-labelledby'):assert x.get('aria-labelledby') in u
  if x.get('role')=='doc-noteref':
   note=r.find(".//*[@id='%s']"%x.get('href')[1:]);assert note.get('role')=='doc-footnote' and note.find('.//{*}a').get('href')=='#'+x.get('id')
   count['footnotes']+=1
  for a in ('href','src'):
   if not x.get(a):continue
   f,_,h=x.get(a).partition('#')
   if f.startswith('https:'):external.append(f);continue
   assert not f or f in files
   assert not h or h in ids(roots[f[:-6] or k])
   count['internal']+=1;count['anchors']+=int(tag(x)=='a')
print('documents',len(roots),'external',external,[(k,count[k]) for k in ['anchors','internal','footnotes','q','blockquote','h1','h2']])
assert len(roots['end'].findall('.//{*}a'))==3
assert external.count('https://github.com/fpqc/doxa')==3 and len(external)==4
assert len(roots['end'].findall('.//{*}a/{*}img'))==2
def canonical(rs):
 d={}
 for k,n in legacy.blocks:
  def get(p):return rs[k].find(".//*[@id='%s%d']"%(p,n))
  x=get('b')
  s=legacy.norm(x.text) if (k,n) in [('ch24',3),('ch15',63),('ch22',25),('ch17',13),('ch32',3),('ch43',40),('ch44',33)] else legacy.extract(x)
  for prefix in ['continuation','rest']:
   if get(prefix)!=None:s+=' '+legacy.extract(get(prefix))
  d[k,n]=s
 return d
def unstyle(root):
 s=ET.tostring(root,encoding='unicode')
 return ET.fromstring(re.sub(r'<(?:\w+:)?span class="capital">([A-Z]+)</(?:\w+:)?span>',r'\1',s))
r6=canonical(et);r7=canonical({k:unstyle(r) for k,r in roots.items()})
d=legacy.blocks.copy()
for row in read('provenance.tsv'):
 l=row['section'],int(row['block']);i=int(row['offset']);a=row['before'];b=row['after']
 assert d[l][i:i+len(a)]==a,(l,row)
 d[l]=d[l][:i]+b+d[l][i+len(a):]
assert d==r6,[(k,v[:50]) for k,v in d.items() if r6[k]!=v][:5]
print('R5->R6 replay',len(d))
rows=[];kept=[]
for (k,n),a in r6.items():
 b=r7[k,n]
 for m in re.finditer(r'\b(?:'+ '|'.join(holds)+r')\w*\b',a,re.I):
  key=next((h for h in holds if m[0].lower()==h or h=='substract' and m[0].lower().startswith(h)),None)
  if key:kept.append([k,n,m.start(),m[0],holds[key]])
 if a==b:continue
 def tokens(s):return list(re.finditer(r"\[Ed\.\]|\w+(?:’\w+)*|[^\w\s]",s))
 x,y=tokens(a),tokens(b)
 i=j=0
 while j<len(y):
  q=y[j]
  if q[0]=='[Ed.]':
   assert (k,n)==('ch38',40)
   p=x[i].start();rows.append([k,n,p,q.start(),'','[Ed.] ',a[max(0,p-48):p],a[p:p+48],'Isaiah note, Molesworth III p. 454']);j+=1;continue
  p=x[i]
  if p[0]!=q[0]:
   reason=reasons[p[0],q[0]]
   rows.append([k,n,p.start(),q.start(),p[0],q[0],a[max(0,p.start()-48):p.start()],a[p.end():p.end()+48],reason])
  i+=1;j+=1
 assert i==len(x)
write('word-diff.tsv','section block original_offset revised_offset before after left right reason',rows)
write('retained.tsv','section block offset form rationale',kept)
for old,target,rev in [(r6,r7,False),(r7,r6,True)]:
 d=old.copy()
 for k,n,i,j,a,b,*rest in reversed(rows):
  if rev:i,a,b=j,b,a
  s=d[k,n];assert s[i:i+len(a)]==a
  d[k,n]=s[:i]+b+s[i+len(a):]
 assert d==target
print('changes',len(rows),collections.Counter(r[-1] for r in rows),'retained',len(kept))
def words(d):return collections.Counter(re.findall(r'\b[a-z]+\b',' '.join(d.values()).lower().replace('[ed.]','')))
a,b=words(r6),words(r7)
keep=[]
for w in 'thou thee doth hath divers spake doeth heareth'.split():
 keep.append([w,a[w],b[w]])
for suffix in ['eth','est']:
 def ends(d):return {w:n for w,n in d.items() if w.endswith(suffix) and w not in ('profest','possest','exprest')}
 diff=set(ends(a).items())^set(ends(b).items());assert diff==(set() if suffix=='eth' else {('nerest',1),('nearest',2),('nearest',3)})
 keep.append(['*'+suffix,sum(ends(a).values()),sum(ends(b).values())])
assert all(x==y for _,x,y in keep)
write('keep.tsv','form R6 R7',keep)
print(keep)
assert all(b[w]==0 for w in spell)
# ensure no unexpected changes to markup or words outside the blocks
for k in et:
 if k in ['contents','notes']:continue
 doc=unstyle(roots[k])
 assert ET.tostring(doc)==ET.tostring(ET.fromstring(new[k+'.xhtml'])),k
print("summary headings",sum(x.get("class")=="summary" for r in roots.values() for x in r.iter()))
for k in ['q','blockquote','em','i','dfn']:
 assert sum(tag(x)==k for r in et.values() for x in r.iter())==count[k]
def stream(root):
 return ' '.join(' '.join(root.itertext()).split())
extras=[]
for k in ['contents','notes','jacket','flyleaf','frontispiece','licence','end']:
 old=stream(et[k]) if k in et else ''
 fresh=stream(roots[k])
 x=old.split();y=fresh.split()
 for typ,i,j,l,m in difflib.SequenceMatcher(None,x,y,autojunk=False).get_opcodes():
  if typ!='equal':extras.append([k,i,l,' '.join(x[i:j]),' '.join(y[l:m])])
write('apparatus.tsv','document old_word new_word before after',extras+[['ch38','-','-','',stream(roots['ch38'].find(".//*[@id='isaiah']"))]])
print('apparatus',len(extras)+1)
(out/'review-for-model.txt').write_text(disclosure+'\nR6 Final to R7. Each array gives section, canonical block, old and new offsets, before, after, left context, right context, reason. The note at ch38 b40 links to Isaiah 66:20–21. See apparatus.tsv for paratext.\n'+''.join(json.dumps(row,ensure_ascii=False)+'\n' for row in rows),'utf8')
