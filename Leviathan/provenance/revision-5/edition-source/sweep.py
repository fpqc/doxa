from corpus import *
strong=[]
changes=readrows(r4/'decisions.tsv')
for k,n,i,a,b,why in readrows(r4/'decisions.tsv'):
 if why in ('continuative colon','independent rationale'):
  loc=k,int(n);i=int(i)
  delta=sum(len(y)-len(x) for u,v,j,x,y,_ in changes if (u,int(v))==loc and int(j)<i)
  a=i+delta;s=blocks[loc];assert s[a:a+len(b)]==b
  strong.append((loc,a,why))
if __name__=='__main__':
 for j,(loc,i,why) in enumerate(strong,1):
  s=blocks[loc];print(j,s[max(0,i-40):i+42])
 for loc,s in blocks.items():
  for m in re.finditer(r'; (?:because|though|as when|than|unless|that is|namely|that is to say|as if|as for example|whereas)\b|, (?:as I \w+(?: \w+){0,3}|in my \w+|in sum|which|who) (?:is|was|are|were|having|being)\b|; \((?!\w+\.|\d)',s):print('X',*loc,s[max(0,m.start()-33):m.end()+30])
  if re.search('setling|aiery|sheweth|setled|governement|lot said|some where|from thence forth',s):
   for m in re.finditer(r'\b(?:\w*setl\w*|aiery|sheweth|governement|lot said|some where|from thence forth)\b',s):print('L',*loc,s[max(0,m.start()-25):m.end()+21])

