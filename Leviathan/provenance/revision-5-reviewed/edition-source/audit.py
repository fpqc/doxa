from compare import *
def regress():
 spec=(src/'specification.md').read_text('utf8')
 def trial(s):
  spans=[]
  for i,j,t,w in candidate(s):
   if not any(i<b and a<j for a,b,_ in spans):spans.append((i,j,t))
  for i,j,t in sorted(spans,reverse=True):s=s[:i]+t+s[j:]
  return s
 checks=[]
 for section in (29,30,31):
  body=spec.split('## '+str(section)+'. ')[1].split('## ')[0]
  for row in body.splitlines():
   if not row.startswith('| ') or 'Constructed input' in row:continue
   a,b=map(str.strip,row.split('|')[1:3])
   if b.startswith(('Retain','Evaluate','Paired')):b=a
   if b.startswith('Consider'):b=a.replace(': for','; for')
   checks.append((a,b))
 checks.append(tuple(re.findall('^> (The reason .+)$',spec.split('## 32. ')[1],re.M)[:2]))
 for a,b in checks:
  assert trial(a)==b,(a,trial(a),b)
  assert trial(b)==b,(b,trial(b))
 print(len(checks),'constructed tests passed twice')
 assert len(checks)==17
def audit():
 records=[];marks=[];flags=[];words=[];risk=[]
 for loc,t in new.items():
  s=blocks[loc]
  a=s.lower().replace('one’s self','oneself').replace('a far off','afar off').replace('in so much as','insomuch as').replace('can derive no thing','can derive nothing')
  for f,g in spell.items():a=re.sub(r'\b'+f+r'\b',g,a)
  assert lexical(a)==lexical(t),loc
  assert re.findall(r'\b\w+eth\b',s.lower())==re.findall(r'\b\w+eth\b',t.lower())
  assert re.findall(r'\d+',s)==re.findall(r'\d+',t)
  assert t.count('“')==s.count('“')+int(loc==('ch36',9)) and t.count('”')==s.count('”')+int(loc==('ch36',9))
  assert t.count('(')-t.count(')')==s.count('(')-s.count(')')
  assert unicodedata.normalize('NFC',t)==t and not re.search('[\ufffdÃÂ]|â€',t)
  delta=0
  for i,j,x,y,w in sorted(decisions[loc]):
   u=i+delta;v=u+len(y);assert t[u:v]==y
   delta+=len(y)-len(x)
   context=t[max(0,u-62):u]+'⟦'+y+'⟧'+t[v:v+62]
   records.append((*loc,i,u,x,y,w,context))
   if lexical(x)!=lexical(y):words.append(records[-1])
   for mark in ';:()“”.,—?!':
    if y.count(mark)>x.count(mark):marks.append((*loc,u,mark,y.count(mark)-x.count(mark),w,context))
   scope=sorted(set(re.findall(r'\b(?:not|only|except|unless|if|all|any|no|none|whatsoever|nor|neither|but|who|which|than)\b',context.lower())))
   if scope or '“' in context or '”' in context or 'boundary' in w:risk.append((*loc,u,w,' '.join(scope),context))
  for m in re.finditer(r'[,;:] \(|\), (?:is|are|was|were|hath|doth)\b|\b(?:which|who) (?:having|being)\b|, (?:as I have [\w ]{1,25}|in my judgement|in sum) (?:is|was|are|were)\b|(?<![,;:—(]) that is to say,|\b(?:and|or), (?:the|an?)\b|, (?:that is|namely), [^,.;:]{2,34} (?:is|are|was|were)\b',t):
   flags.append((*loc,m.start(),'possible boundary',t[max(0,m.start()-52):m.end()+60]))
 write('spans.tsv','section block R4_offset R5_offset before after function result',records)
 write('lexical.tsv','section block R4_offset R5_offset before after function result',words)
 write('new-marks.tsv','section block R5_offset mark added function result',marks)
 write('scope.tsv','section block R5_offset function nearby_terms result',risk)
 write('parentheses.tsv','number section block start end decision function R4_context',parent)
 write('r4-boundaries.tsv','number section block offset R4_function R5_decision R4_context',prior)
 assert all((k,n) in {(r[1],r[2]) for r in cases} for k,n,*_ in flags)
 reviewed=[2,3,7,10,11,15,16,17,18,20,22,28,33,37,44,45,46,49,50]
 annotated=[]
 for row,num in zip(flags,reviewed,strict=True):
  assert row[:2]==cases[num-1][1:3]
  annotated.append((*row,num,'Reviewed',cases[num-1][-2]))
 write('rescan.tsv','section block R5_offset screen context original_id status reason',annotated)
 write('review-queue.tsv','section block R5_offset screen context',[])
 print('spans',len(records),len(words),'flag',len(flags),'parent',Counter(r[5] for r in parent),'boundaries',Counter(r[5] for r in prior),'marks',Counter(r[3] for r in marks))

def verify():
 with ZipFile(out/'Leviathan-r5.epub') as z:
  assert z.testzip() is None
  roots={f:ET.fromstring(z.read(f)) for f in z.namelist() if f.endswith('.xhtml')}
  counts=Counter(tag(x) for root in roots.values() for x in root.iter());print(counts)
  assert not set(counts)&set('i b emulated big small br hr font center u strong div'.split())
  for root in roots.values():
   for x in root.iter():
    assert 'style' not in x.attrib
    if tag(x)=='span':assert x.get('lang')=='la'
    if tag(x)=='q':assert not re.search('[“”]',spoken(x))
  with ZipFile(base/'revision-5'/'Leviathan-r5.epub') as oldzip:
   for f,root in roots.items():
    previous=ET.fromstring(oldzip.read(f))
    assert {x.get('id') for x in previous.iter()}<={x.get('id') for x in root.iter()}
    if f[:-6] in order:
     for elem in previous.iter():
      if re.fullmatch(r'b[0-9]+',elem.get('id','')):
       loc=f[:-6],int(elem.get('id')[1:])
       assert extract(elem)==initial[loc]
       assert lexical(initial[loc])==lexical(new[loc])
  ids={f:{x.get('id'):x for x in root.iter() if x.get('id')} for f,root in roots.items()}
  for f,root in roots.items():
   assert len(ids[f])==sum(bool(x.get('id')) for x in root.iter())
   assert set(ids[f])=={x.get('id') for x in et[f[:-6]].iter() if x.get('id')}
  for (k,n),v in new.items():
   x=ids[k+'.xhtml']['b'+str(n)]
   assert canonical(roots[k+'.xhtml'],(k,n))==v,(k,n)
  links=roots['contents.xhtml'].findall('.//{*}a')
  for a in links:
   f,_,frag=a.get('href').partition('#')
   assert f in roots and (not frag or frag in ids[f])
   if frag:assert extract(ids[f][frag].find('{*}h2'))==a.text
  assert len(links)==730 and counts['h2']==675
  print('Verified',len(links),'links and',len(new),'blocks')
 for name,old in [('revision-diff',blocks),('word-diff',orig),('r3-to-r5',third),('review-diff',initial)]:
  back=new.copy()
  for k,n,i,j,u,v,*_ in reversed(readrows(out/(name+'.tsv'))):
   loc=k,int(n);s=back[loc];j=int(j);assert s[j:j+len(v)]==v
   back[loc]=s[:j]+u+s[j+len(v):]
  assert back==old
 print('Four inverse diffs passed')
if __name__=='__main__':
 regress();audit();publish();review(new);verify();import inventory



