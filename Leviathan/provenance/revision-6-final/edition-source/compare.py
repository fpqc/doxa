from edit import *
tok=re.compile(r"\w+(?:’\w+)*|[^\w\s]")
def classify(a,b,loc):
 if (a.strip(),b.strip()) in [('or','of'),('my','may')]:return 'CORR'
 if a.strip(' ,;:').lower()=='then' and b.strip(' ,;:').lower()=='than':return 'ORTH-C'
 if a.lower()==b.lower():return 'CAPS'
 if a.strip()==b.strip():return 'TYPO'
 if '(' in a+b or ')' in a+b:return 'PAREN'
 if 'etc' in b.lower() or '&c' in a.lower():return 'ABBR'
 if not re.search(r'[a-zA-Z]',a+b):return 'PUNC'
 if lexical(a)==lexical(b):return 'PUNC'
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

