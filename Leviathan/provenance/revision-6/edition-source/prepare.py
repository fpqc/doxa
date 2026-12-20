from align import *
from rapidfuzz.fuzz import partial_ratio_alignment as match
import bisect
pat=re.compile(r"\w+(?:[’']\w+)*|&")
def pi(d):
 q=defaultdict(list)
 for l,v in d.items():
  ix=0
  for k,t in group(l,v):
   ix=v.index(t,ix)
   q[k].extend((l,ix+m.start(),ix+m.end(),m[0]) for m in pat.finditer(t))
 return q
def generate():
 g=pi(orig);r=pi(blocks)
 ox=dict(zip(K,Path('oxbody.txt').read_text('utf8').splitlines()));ox.update({k:Path('ox'+k+'.txt').read_text('utf8') for k in ('head','marg')})
 def clean(s):return re.sub('[^a-z0-9]','',s.lower()).replace('f','s').replace('j','i').replace('v','u')
 raw=json.load(open('si.json'));pags=[clean(s) for s in raw]
 pg=[0]
 for p in pags:pg.append(pg[-1]+len(p))
 scan=''.join(pags)
 def getpage(s,est):
  a=max(0,est-14);z=min(len(pg)-1,est+14)
  t=clean(s);hit=match(t,scan[pg[a]:pg[z]])
  pos=pg[a]+hit.dest_start;page=bisect.bisect_right(pg,pos)
  return page,round(hit.score),pos-pg[page-1],hit.dest_end-hit.dest_start
 choices=set(map(int,Path('select.txt').read_text().split()))
 result={};offset=Counter();delta=Counter();prior=13
 for row in readrows(out/'collation.tsv'):
  id,k,_,_,i,cat,a,b,c,d,pre,post=row;i=int(i);id=int(id)
  j=i+offset[k];h=i+delta[k];offset[k]+=len(b.split())-len(a.split());delta[k]+=len(c.split())-len(a.split())
  assert b==' '.join(u[-1] for u in r[k][j:j+len(b.split())]),(id,b,j)
  if id not in choices and k!='marg':continue
  if k not in ('head','marg') and k!=locals().get('last'):last=k;T=list(pat.finditer(ox[k]))
  if k=='marg':T=list(pat.finditer(ox[k]))
  l,m,w,u=r[k][j];e=m
  if b:
   l2,_,e,_=r[k][j+len(b.split())-1]
   if l!=l2:continue
  s=blocks[l]
  if c:
   v=ox[k][T[h].start():T[h+len(c.split())-1].end()]
   assert tokens(v)==c.split()
  else:v=''
  if k=='marg' and id not in choices:continue
  p=getpage(' '.join([pre,c,post]),prior if k!='marg' else 200)
  if k!='marg' and p[1]>68:prior=p[0]
  result[id]=[l,m,e,s[m:e],v,s[max(m-49,0):m],s[e:e+49],p,d,a]
 json.dump(result,open('prepared.json','w'))
if __name__=='__main__':generate()
