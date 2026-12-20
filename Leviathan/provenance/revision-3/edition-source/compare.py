from build import *
tok=re.compile(r"\w+(?:’\w+)*|[^\w\s]")
def classify(a,b,loc):
 if a.strip(' .,;:') in typos or loc==('ch41',14) and a=='..':return 'CORR'
 if a.strip(' ,;:').lower()=='then' and b.strip(' ,;:').lower()=='than':return 'ORTH-C'
 if a.lower()==b.lower():return 'CAPS'
 if a.strip()==b.strip():return 'TYPO'
 if loc in quotes and any(w in a+b for w in '“”'):return 'CORR'
 if '(' in a+b or ')' in a+b:return 'PAREN'
 if 'etc' in b.lower() or '&c' in a.lower():return 'ABBR'
 if not re.search(r'[a-zA-Z]',a+b):return 'PUNC'
 if a.strip() in typos:return 'CORR'
 if a.lower().strip() in ('then','humane','therefor','streight','sais') or '’' in a+b:return 'ORTH-C'
 if len(lexical(a))!=len(lexical(b)) or '-' in a+b:return 'COMP'
 return 'ORTH'
def diff(a,b,loc):
 ma=list(tok.finditer(a));mb=list(tok.finditer(b));i=j=0
 left=[x[0].lower() for x in ma];right=[x[0].lower() for x in mb]
 for si,sj,n in SequenceMatcher(lambda value: not value[0].isalnum(),left,right,autojunk=False).get_matching_blocks():
  x=ma[si].start() if n else len(a);y=mb[sj].start() if n else len(b)
  if a[i:x]!=b[j:y]:
   u=i;v=j
   while u<x and v<y and a[u]==b[v]==' ':u+=1;v+=1
   yield u,v,a[u:x],b[v:y],classify(a[u:x],b[v:y],loc)
  for k in range(n):
   p=ma[si+k];q=mb[sj+k]
   if k>0 and a[i:p.start()]!=b[j:q.start()]:yield i,j,a[i:p.start()],b[j:q.start()],'TYPO'
   if p[0]!=q[0]:yield p.start(),q.start(),p[0],q[0],'CAPS'
   i=p.end();j=q.end()
def review(new):
 titles={};data=[];totals={}
 for k in order:
  heading=next(t for loc,t in new.items() if loc[0]==k and tag(nodes[loc])=='h1')
  titles[k]=(new[k,1]+' ' if k.startswith('ch') else '')+heading
  if k=='dedication':titles[k]='Dedication'
 for old,name in ((blocks,'revision-diff'),(orig,'word-diff')):
  rows=[];counts=Counter()
  for loc,b in new.items():
   a=old[loc];changes=list(diff(a,b,loc));end=0;back=0;joined=[];inverted=[]
   for i,j,u,v,c in changes:
    assert a[i:i+len(u)]==u and b[j:j+len(v)]==v and i>=end and j>=back
    joined.extend((a[end:i],v));inverted.extend((b[back:j],u))
    end=i+len(u);back=j+len(v);counts[c]+=1
    level={'CAPS':'D','PUNC':'D','TYPO':'A','PAREN':'D','ABBR':'A','COMP':'C','ORTH':'B','ORTH-C':'C','CORR':'E'}[c]
    rows.append((*loc,i,j,u,v,level,c,a[max(0,i-30):i]+'⟦'+u+'⟧'+a[end:end+30]))
   assert ''.join(joined)+a[end:]==b and ''.join(inverted)+b[back:]==a
   if old is blocks:data.append([*loc,a,b,changes])
  totals[name]=dict(counts);print(name,len(rows),counts)
  write(name+'.tsv','section block source_offset R3_offset before after class category context',rows)
 flags=collections.Counter((k,int(n)) for k,n,*_ in readrows(out/'review-queue.tsv'))
 for r in data:r.append(flags[r[0],r[1]])
 page=(src/'compare.html').read_text('utf8').replace('/*DATA*/',json.dumps([titles,data],ensure_ascii=False,separators=(',',':')).replace('<','\\u003c'))
 (out/'review.html').write_text(page,encoding='utf8')
 (src/'counts.json').write_text(json.dumps(totals,indent=2),encoding='utf8')
if __name__=='__main__':
 with ZipFile(out/'Leviathan-r3.epub') as z:
  rs={}
  for k in order:
   root=ET.fromstring(z.read(k+'.xhtml'))
   for x in root.iter():
    name=x.get('id','')
    if name.startswith('b') and name[1:].isdigit():rs[k,int(name[1:])]=(text if tag(x) in ('section','blockquote') else bodytext)(x)
  assert list(rs)==list(blocks)
  review(rs)

