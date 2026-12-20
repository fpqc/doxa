from edit import *
from rapidfuzz.distance import Levenshtein
ev=json.load(open('evidence.json'))
ctx={}
for i,(l,m,e,b,o,pre,post,h,mo,g) in ev.items():
 l=tuple(l);s=B[l]
 def at(v):
  for typ,a,z,c,d in Levenshtein.opcodes(blocks[l],s):
   if a<=v<z:return c+v-a if typ=='equal' else c
  return len(s)
 j=at(m);end=at(e)
 ctx[i]=[l,j,end,s[j:end],s[max(0,j-60):j],s[end:end+60],h[0],o,mo]
json.dump(ctx,open('fast.json','w'))

