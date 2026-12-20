from source import *
from rapidfuzz.distance import Levenshtein as L
K=['dedication','introduction']+[f'ch{i:02}' for i in range(1,48)]+['review']
def toks(t):return list(re.finditer(r"\w+(?:[’']\w+)*[’']?|&",t))
def norm(s):return s.casefold().replace('’','').replace("'","").replace('æ','ae').replace('œ','oe').replace('&','and')
def screen(B):
 rows=[];gaps=[];counts=[];flag=[]
 for a in ['ox','mo']:
  for k,t in zip(K,(wit/(a+'body.txt')).read_text('utf8').splitlines(),strict=True):
   W=[(l,m) for l,s in B.items() if l[0]==k for m in toks(s)]
   Y=toks(t);x=[norm(m[0]) for l,m in W];y=[norm(m[0]) for m in Y]
   counts.append((k,a,len(x),len(y)))
   for ty,i,j,h,z in L.opcodes(x,y):
    if ty=='equal':
     for b in range(h,z):
      if '’' not in Y[b][0] and "'" not in Y[b][0]:continue
      l,m=W[i+b-h];s=B[l]
      if not re.search('[’\']',m[0]) and re.search("s[’']$|[’']s$",Y[b][0],re.I):rows.append([*l,m.start(),a,m[0],Y[b][0],s[max(0,m.start()-22):m.start()]+'['+m[0]+']'+s[m.end():m.end()+20]])
    else:
     l,m=W[min(i,len(W)-1)];s=B[l];u=' '.join(q[0] for _,q in W[i:j]);v=' '.join(q[0] for q in Y[h:z])
     if re.search(r'\b(?:entended|darkned|strengthned|sweetned|weakning|hearkning|nerest|seisure)\b',u,re.I):flag.append((l,u,v))
     if z-h>=2 and ty=='insert':gaps.append([*l,a,i,v,s[max(0,m.start()-26):m.start()]+'[]'+s[m.start():m.start()+24]])
 for f,h,items in [('possessive-screen','section id offset witness R6 comparative context',rows),('gaps','section id witness token inserted context',gaps),('coverage','section witness R6 historical',counts)]:write(f+'.tsv',h,items)
 print(len(rows),len(gaps),flag)
 for g in gaps:print(*g[:3],g[4][:125])
if __name__=='__main__':screen(B)
