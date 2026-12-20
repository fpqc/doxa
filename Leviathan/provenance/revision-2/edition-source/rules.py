from source import *
from html import escape as esc,unescape
from zipfile import ZIP_DEFLATED,ZIP_STORED
from hashlib import sha256
from pathlib import Path
root=Path(__file__).resolve().parent
inputs=[base/f for f in ('Gutenberg-3207-original.epub','Leviathan.epub','word-diff.tsv','spellings.tsv')]+[root/'specification.md']
manifest=root/'baseline.sha256'
checks=''.join(sha256(p.read_bytes()).hexdigest()+'  '+p.name+'\n' for p in inputs)
if not manifest.exists():manifest.write_text(checks,encoding='utf8')
assert manifest.read_text('utf8')==checks
with ZipFile(base/'Leviathan.epub') as z:
 baseline={f:z.read(f).decode('utf8') for f in z.namelist()}
old={(k,int(n),int(j)):(a,b) for k,n,j,a,b,_ in rows('word-diff.tsv')}
assert len(old)==11034
pattern=re.compile('[A-Za-z]+(?:-[A-Za-z]+)*')
blocks={}; changes=[]; counts=collections.Counter(); samples={}; content={}; titles={}; sections={}; order=[]
delta=[]; marked={}; first={}; risk=[]; ledger=[]; protected=[]
# Positive selections in the pinned Gutenberg reading order, excluding title and contents.
roles={1,2,3,4,15,18,32,40,41,42,48,50,53,54,55,59,60,66,81,100,103,106,107,118,119,137,139,141,151,179,181,190,197,198,204,210,219,224,234,235,238,258,260,261,263,266,287,290,291}
plural_gods=set(range(22))-{9}|{23,24,25,30,31,37,47,48,55,56,60,63,105,111,112,156,158,161,162,163,188,191,192,193,195,196,198,199,203,204,206,207}
seen=collections.Counter()
poss=set('mans mens anothers childs childrens saviours adams pauls abrahams solomons sauls peters bellarmines jacobs aristotles seldens caesars pharaohs aarons matthews'.split())
add=dict(mony='money',wils='wills',smel='smell',sence='sense',divel='devil',lyons='lions',scholers='scholars',stile='style',stileth='styleth',doctrin='doctrine',publikely='publicly',fals='falls',falshood='falsehood',falsly='falsely',dyed='died',coyn='coin',coelestiall='celestial',aswell='as well')
hold={'white-nesse':'A05','round-nesse':'A05','in-powred':'A05','free-man':'E09','sommer-ilands':'E01','circaean':'E01','lycaeum':'E01','praetors':'A10','dis-prepare':'C02','entended':'E06','ministery':'C04','oftner':'C04','wandring':'C04','hearkning':'C04','sweetned':'C04','strengthned':'C04','darkned':'C04','threatning':'C04','threatnings':'C04','weakning':'C04'}

def casing(w,t):
 if w.isupper():return t.upper()
 return t[0].upper()+t[1:] if w[0].isupper() else t
def possessive(w):return w[:-1]+'’'+w[-1]
def one(w,v,left,right):
 a=w.lower()
 if a in hold:return w,hold[a]
 if a=='bee' and left.endswith('Is, or '):return w,'A05'
 if a=='vertue' and left.endswith(('In-powred ','In-blown ')):return w,'A05'
 if a=='moses' and right.startswith((' seat',' Law')):return w+'’','A02'
 if a=='pretenders' and right.startswith(' own consciences'):return w+'’','A02'
 if a=='captaines' and right.startswith(' leave') and left.endswith('his '):return possessive(v),'B02+A02'
 if (a,right.split(' ',2)[1] if right.startswith(' ') else '') in {('contractors','hand'),('fathers','Kingdome.')} or (a in ('distinctions','healths','honours','elects') and right.startswith(' sake')):return possessive(w),'A02'
 if a=='pauls-church':return 'Paul’s Church','A02+A03'
 if a=='mens' and right.startswith('’'):return w,'E06'
 if a in poss or a=='ones' and not left.endswith('evill '):return possessive(w),'A02'
 if a in ('kings','lords','popes','soveraigns','soveraignes','gods','christs'):
  group=a if a in ('gods','christs') else 'roles'
  i=seen[group];seen[group]+=1
  use=i in roles if group=='roles' else i not in (plural_gods if a=='gods' else {0,19,20,24})
  if use:return possessive(v),'A02' if v==w else 'B03+A02'
 if a in add:return casing(w,add[a]),'A01' if a in ('fals','dyed','lyons') else 'A03' if a=='aswell' else 'A04'
 return v,'v1'
join={'it self':'itself','it selfe':'itself','my self':'myself','my selfe':'myself','our selves':'ourselves','your selfe':'yourself','your selves':'yourselves','thy selfe':'thyself','in stead':'instead','can not':'cannot','an other':'another','any body':'anybody','some body':'somebody','no body':'nobody','any thing':'anything','some thing':'something','every thing':'everything'}
def eligible(pair,right):
 if pair=='some body' and 'representeth' in right[:40]:return False
 if pair=='some thing' and right.lower().startswith(' visible'):return False
 if pair=='any thing' and right.startswith((' properly a Body',', but body',' but Bodies')):return False
 return True

def record(s,key):
 s=' '.join(s.split());n=len(blocks.setdefault(key,[]))+1
 ms=list(pattern.finditer(s));prior=[];spans=[]
 for j,m in enumerate(ms,1):
  a=m[0];x,y=old.pop((key,n,j),(a,a));assert x==a
  prior.append(y)
 last=0;orig=prev=new='';views=['','','',''];i=0
 while i<len(ms):
  m=ms[i];j=i+1;start=m.start();end=m.end();a=m[0];v=prior[i]
  b,rule=one(a,v,s[:start],s[end:])
  if i+1<len(ms) and s[end:ms[i+1].start()]==' ':
   pair=s[start:ms[i+1].end()]
   if pair in join or pair=='In stead':
    if eligible(pair,s[ms[i+1].end():]):
     i+=1;end=ms[i].end();a=pair;v+=' '+prior[i];b=casing(a,join[pair.lower()]);rule='A09' if 'self' in a or 'selves' in a or a.lower() in ('in stead','can not','an other') else 'A03'
  i+=1
  loc=(key,n,j);pre=s[last:start];last=end
  context=s[max(0,start-45):start]+'[-'+a+'-]{+'+b+'+}'+s[end:end+45]
  if rule in ('A05','E09','E01','E06','C01','C02','C04','A10','A07'):
   protected.append((*loc,a,rule,s[max(0,start-36):end+36]))
  if a!=b:
   if rule=='v1':
    rule='B04' if a.lower().endswith('eth') or a.lower() in ('beleevest','commest') else 'A03' if '-' in a else 'v1'
   changes.append((*loc,a,b,context.strip()))
   p=a.lower(),b.lower();counts[p]+=1;samples.setdefault(p,context)
   ledger.append((*loc,rule,a,b,len(new)+len(pre)))
  if v!=b:delta.append((*loc,a,v,b,rule,s[max(0,start-45):end+45]))
  if a!=b or v!=b:
   for q,(u,t) in enumerate(((a,b),(v,b))):
    views[q*2]+=esc(s[spans[q] if len(spans)>q else 0:start])+('<del>'+esc(u)+'</del>' if u!=t else esc(u))
    views[q*2+1]+=esc(s[spans[q] if len(spans)>q else 0:start])+('<ins>'+esc(t)+'</ins>' if u!=t else esc(t))
   spans=[end,end]
  orig+=pre+a;prev+=pre+v;new+=pre+b
 tail=s[last:];assert orig+tail==s
 prev+=tail;new+=tail
 marked[key,n]=[v+esc(s[spans[0] if spans else 0:]) for v in views]
 first[key,n]=prev
 blocks[key].append((s,new))
 return esc(new)
# The classification is formatted separately after its full source block is recorded.
lex={a:b for a,b,*_ in rows('spellings.tsv')}
lex.update(add)
def edit(s):return pattern.sub(lambda m:casing(m[0],lex[m[0].lower()]) if m[0].lower() in lex else m[0],s)

