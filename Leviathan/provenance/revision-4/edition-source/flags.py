from corpus import *
flags=readrows(r3/'review-queue.tsv')
punc=re.compile(r'\b(?:[\w’]+, (?:is|are|was|were|hath|doth|may|must|can)\b|(?:more|less|rather|other|longer|otherwise) then\b|\w+; (?:because|unless|though|which)\b)')
hits={}
for loc,s in blocks.items():
 if loc==("ch09",6):continue
 ms=list(punc.finditer(s))
 ids=[i for i,(k,n,_,why,c) in enumerate(flags,1) if (k,int(n))==loc and why.startswith('possible')]
 for m,i in zip(ms,ids,strict=True):
  a=m.start()+len(m[0].split()[0])-1
  assert flags[i-1][-1]==s[max(0,m.start()-40):m.end()+40]
  hits[i]=loc,a
if __name__=='__main__':
 for i,(k,n,_,why,c) in enumerate(flags,1):
  if i not in hits: print(i,c)
  else:
   loc,a=hits[i];s=blocks[loc]
   if int(sys.argv[1])<=i<=int(sys.argv[2]): print(i,s[max(0,a-34):a+12])

