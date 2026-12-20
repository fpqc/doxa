from verify7 import *
def diff(old,target):
 token=re.compile(r"\w+(?:’\w+)*|[^\w\s]")
 for (k,n),s in old.items():
  f=target[k,n]
  if s==f:continue
  x=list(token.finditer(s));y=list(token.finditer(f));u=v=0;groups=[]
  def add(i,j):
   if s[u:i]!=f[v:j]:
    groups.append([k,n,u,v,s[u:i],f[v:j],s[max(0,u-32):u],s[i:i+32]])
  for i,j,l in difflib.SequenceMatcher(lambda t:not t[0].isalnum(),[m[0].lower() for m in x],[m[0].lower() for m in y],autojunk=False).get_matching_blocks():
   if not l:add(len(s),len(f));break
   for a,b in zip(x[i:i+l],y[j:j+l]):
    add(a.start(),b.start());u,v=a.start(),b.start()
    add(a.end(),b.end());u,v=a.end(),b.end()
  check=s;back=f
  for _,_,i,j,g,h,*_ in reversed(groups):
   check=check[:i]+h+check[i+len(g):];back=back[:j]+g+back[j+len(h):]
  assert check==f and back==s
  yield from groups
g=list(diff(legacy.orig,r7))
write('Gutenberg-R7.tsv','section block original_offset revised_offset before after left right',g)
print('Gutenberg-R7',len(g))

