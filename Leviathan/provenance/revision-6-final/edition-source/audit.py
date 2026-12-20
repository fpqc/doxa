from build import *
from compare import diff
book=out/'Leviathan-r6-final.epub'
with ZipFile(book) as z:
 assert z.testzip()==None and z.namelist()[0]=='mimetype' and not z.getinfo('mimetype').compress_type
 assert set(z.namelist())==set(data)
 root={f[:-6]:ET.fromstring(z.read(f)) for f in z.namelist() if f.endswith('.xhtml')}
 z.extractall(tmp/'proof')
 for f in ['cover.svg','META-INF/container.xml']:assert z.read(f).decode()==data[f]
 ids=lambda x:[a.get('id') for a in x.iter() if a.get('id')]
 for k,r in root.items():
  assert len(ids(r))==len(set(ids(r))) and set(ids(et[k]))<=set(ids(r)),k
  for a in r.iter(ns+'a'):
   f,_,part=a.get('href').partition('#');assert (not f or f[:-6] in root) and (not part or part in ids(root[f[:-6] or k]))
  for x in r.iter():
   if x.get('aria-labelledby'):assert x.get('aria-labelledby') in ids(r)
   if tag(x)=='q':assert not re.search('[“”]',spoken(x))
   assert tag(x) not in ['i','b','font','u','center','br']
 for l,t in B.items():
  assert words(root[l[0]],l)==t,l
  assert norm(t)==t and not re.search(' ,| \\.|,,|;;',t) or t==blocks[l],l
 cnt=Counter(tag(a) for r in root.values() for a in r.iter())
 print('elements',cnt)
 print('language',Counter(x.get('lang') for r in root.values() for x in r.iter(ns+'span')))
 print('nested q',sum(len(x.findall('.//{*}q')) for r in root.values() for x in r.iter(ns+'q')))
 print('chapters',len([k for k in root if k.startswith('ch')]))
for x,y,path in [(blocks,A,'emendations.tsv'),(A,R6,'modernization.tsv')]:
 d=x.copy()
 for reverse in [False,True]:
  rows=readrows(out/path)
  for _,k,n,m,a,b,*tail in (reversed(rows) if reverse else rows):
   if reverse:a,b=b,a
   l=k,int(n);s=d[l];j=int(m);assert s[j:j+len(a)]==a;d[l]=s[:j]+b+s[j+len(a):]
  assert d==(x if reverse else y)
 print(path,len(rows),Counter(v[6] for v in rows),sum('image' in v[9] for v in rows))
for old,f in [(blocks,'revision-diff'),(orig,'word-diff'),(R6,'final-pass')]:
 rows=[]
 for l,t in B.items():
  before=old[l];r=before;back=t
  for i,j,u,v,_ in reversed(list(diff(before,t,l))):
   r=r[:i]+v+r[i+len(u):];back=back[:j]+u+back[j+len(v):]
   rows.append([*l,i,j,u,v,before[max(0,i-33):i],before[i+len(u):i+len(u)+33]])
  assert r==t and back==before,l
 rows.sort(key=lambda r:(order.index(r[0]),r[1],r[2],r[3]))
 write(f+'.tsv','section block original_offset revised_offset before after left right',rows)
 print(f,len(rows))
 if old is R6:
  (out/'final-pass.txt').write_text('R6 Reviewed to R6 Final. Section, block, before and after offsets, old and new text, left and right context. See notes.tsv for moved references.\n'+''.join(json.dumps(row,ensure_ascii=False)+'\n' for row in rows),'utf8')
 if old is blocks:
  (out/'review-for-model.txt').write_text("R5 Reviewed to R6 Final. See notes.tsv for moved references. Each JSON array contains section, block, original offset, revised offset, before, after, left context, right context.\n"+''.join(json.dumps(row,ensure_ascii=False)+'\n' for row in rows),'utf8')
(src/'r6a.json').write_text(json.dumps([[*l,s] for l,s in A.items()],ensure_ascii=False),'utf8')
for name,d in [('G',orig),('R5',blocks),('A',A),('B',B)]:
 s=' '.join(d.values());print(name,len(lexical(s)),[lexical(s).count(t) for t in ('doeth','heareth')])
print(digest(book))
