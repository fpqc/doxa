from corpus import *
from rapidfuzz.distance import Levenshtein as lev
import unicodedata as ud
def tokens(s):return re.findall(r"\w+(?:[’']\w+)*|&",s)
def key(t):return ud.normalize('NFKC',t.casefold()).replace('’','').replace("'","").replace('æ','ae').replace('œ','oe').replace('&','and')
def flat(s):return ''.join(map(key,s))
K=[k for k in order if not k.startswith('part') and k!='title']
def group(l,v):
 k,n=l;x=nodes[l]
 if k=='title' or k.startswith('part') or tag(x)=='h1' or x.get('class')=='number':yield 'head',v
 elif l in headers:
  i=len(extract(x)) if v==blocks[l] else len(v.split(' ')[0])
  if v!=blocks[l]:
   a=tokens(extract(x));b=tokens(v)
   i=list(re.finditer(r"\w+(?:[’']\w+)*|&",v))[len(a)-1].end()
  yield 'marg',v[:i];yield k,v[i:]
 elif tag(x)=='h2':yield 'marg',v
 else:yield k,v
def project(d):
 r=defaultdict(list)
 for l,s in d.items():
  for k,v in group(l,s):r[k].extend((l,t) for t in tokens(v))
 return r
def alt(n):
 r={k:tokens(v) for k,v in zip(K,(src/(n+'body.txt')).read_text('utf8').splitlines(),strict=True)}
 for k in ('marg','head'):r[k]=tokens((src/(n+k+'.txt')).read_text('utf8'))
 return r
def normal(t):return list(map(key,t))
def run():
 g=project(orig);r=project(blocks);o=alt('ox');m=alt('mo');rows=[];stats=[]
 for k in g:
  A=[t for l,t in g[k]];B=[t for l,t in r[k]];C=o[k];D=m[k]
  streams=[A,B,C,D];stats.append([k,*map(len,streams)])
  # align each stream to Gutenberg and unite overlapping edits
  edges=[];maps=[]
  for h,F in enumerate(streams):
   lut={};right={}
   for ty,i,j,u,v in lev.opcodes(normal(A),normal(F)):
    if ty=='equal':
     for a in range(i,j+1):lut.setdefault(a,u+a-i);right[a]=u+a-i
    else:
     edges.append((i,j));lut.setdefault(i,u);lut.setdefault(j,v)
   right[len(A)]=len(F);maps.append((lut,right))
  runs=[]
  for i,j in sorted(edges):
   if runs and i<=runs[-1][1]:runs[-1][1]=max(j,runs[-1][1])
   else:runs.append([i,j])
  for i,j in runs:
   vals=[]
   for F,(lut,right) in zip(streams,maps):
    a=lut[i];b=right[j]
    vals.append(F[a:b])
   a,b,c,d=map(flat,vals)
   cat='parallel' if a==c and b==d else 'agree' if b==c else 'both' if c==d else 'mo' if a==c else 'ox' if b==d else 'mixed'
   l=g[k][min(i,len(A)-1)][0]
   rows.append([len(rows)+1,k,*l,i,cat,*[' '.join(v) for v in vals],' '.join(A[max(0,i-6):i]),' '.join(A[j:j+6])])
 write('collation.tsv','ID stream section block word class Gutenberg R5 Oxford Molesworth preceding following',rows)
 write('coverage.tsv','stream Gutenberg R5 Oxford Molesworth',stats)
 print(Counter(x[5] for x in rows))
if __name__=='__main__':run()
