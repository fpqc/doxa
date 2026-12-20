from corpus import *
import platform
print('R3 release check',platform.python_version())
with ZipFile(out/'Leviathan-r3.epub') as z:
 new={}
 for k in order:
  for x in ET.fromstring(z.read(k+'.xhtml')).iter():
   ident=x.get('id','')
   if re.fullmatch('b[0-9]+',ident):
    new[k,int(ident[1:])]=text(x) if tag(x) in ('section','blockquote') else norm(''.join(x.itertext()))
 assert len(new)==2082
for f,srcmap in [('word-diff.tsv',orig),('revision-diff.tsv',blocks)]:
 r=readrows(out/f)
 check=new.copy()
 for k,n,i,j,a,b,*rest in reversed(r):
  loc=k,int(n);j=int(j);s=check[loc];assert s[j:j+len(b)]==b
  check[loc]=s[:j]+a+s[j+len(b):]
 assert check==srcmap
 print(f,len(r),'edits independently reversed')
print('Lexical flags',collections.Counter(r[3] for r in readrows(out/'review-queue.tsv')))
print('Corrections',collections.Counter(r[-1] for r in readrows(out/'corrections.tsv')))
print('Navigation labels',len(readrows(out/'summaries.tsv')))
print('Verb counts',[(a,len(re.findall(r'\b'+a+r'\b',' '.join(new.values()),re.I))) for a in ['doeth','heareth','hath','doth','saith']])
print('Summary sample',new['ch14',5])
print('SHA256',digest(out/'Leviathan-r3.epub'))
