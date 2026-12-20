from compare import *
def audit():
 rows=[];defer=[];corr=[];lex=[]
 for i,(k,n,_,why,c) in enumerate(flags,1):
  loc=k,int(n);s=blocks[loc]
  if i in hits:
   loc,a=hits[i];item=plans[loc].get(a)
   context=s[max(0,a-70):a]+'⟦'+s[a]+'⟧'+s[a+1:a+65]
   if item:status='Modernized';reason=item[-1]
   elif i==612:status='False positive';reason='Temporal or comparative then. See lexical flag 611.'
   elif any(k0<=a<k0+len(v[0]) for k0,v in plans[loc].items()):status='Modernized';reason='paired punctuation'
   elif i in (1,2,10,12,16,32,41,44,47,56,58,59,60,65,71,79,81,91,97,103,114,120,142,143,153,158,162,174,181,189,196,216,218,219,221,222,227,245,247,255,261,266,270,272,297,300,321,328,330,337,339,345,346,370,372,377,386,401,407,409,427,434,435,439,452,465,471,472,478,482,489,513,524,539,544,548,561,580,581,586,589,598,599,602,616,620,630,645,647,649,671,677,682,698,703,704,711,713,716,719,730,731,736,743,744,753,763,780,784,785,794,826,828,849,857,861):
    status='Retained';reason='Boundary of an aside, apposition, introductory expression or subordinate construction'
   else:status='Deferred';reason='Potential scope or cadence boundary. Keep the existing pause pending close reading.'
  else:
   context=c
   status='Protected';reason='Preserve possible syllabic, consonant or historical vocabulary distinction'
   if i in (40,111,240,611,777):
    status='Deferred';reason='No uniquely established source repair'
   if i==3:reason='Historical noun. No lexical substitution.'
  rows.append((i,k,n,status,reason,context))
  if status=='Deferred':defer.append((k,n,i,why,context))
 for loc,s in blocks.items():
  t=new[loc]
  a=s.lower()
  for f,(g,why) in repairs.items():
   if f in a:
    assert g in t
    corr.append((*loc,f,g,why));a=a.replace(f,g)
  for f,g in orth.items():
   if f=='practise':a=re.sub(r'(?<!to )\bpractise\b','practice',a)
   else:a=re.sub(r'\b'+f+r'\b',g.lower(),a)
  a=re.sub(r'\b(no where|thy self|it self)\b',lambda m:m[0].replace(' ',''),a)
  for i,(old,b,why) in plans[loc].items():
   if old.lower()!=b.lower() and lexical(old)!=lexical(b):lex.append((*loc,i,old,b,why))
  # Compare every token in sequence after enumerated source repairs and the allowed divisions.
  def words(u):return lexical(re.sub(r'\b(every one|any one|some one|any thing|some thing)\b',lambda m:m[0].replace(' ',''),u.lower()))
  assert words(a)==words(t), (loc,[p for p in SequenceMatcher(None,words(a),words(t),autojunk=False).get_opcodes() if p[0]!='equal'][:4])
  assert re.findall(r'\d+',s)==re.findall(r'\d+',t)
  assert re.findall(r'\b\w+eth\b',s.lower())==re.findall(r'\b\w+eth\b',t.lower())
  assert t.count('“')==t.count('”') or loc in [('ch38',35),('ch38',39)]
  assert t.count('(')==t.count(')') or loc==('ch09',6)
  assert unicodedata.normalize('NFC',t)==t and not re.search('[\ufffdÃÂ]|â€',t)
 assert len(rows)==877 and len(corr)==2
 for key in ('is such manner, as water','and it his duty','as no man profit','the two later (which are translated crime)','no intelligible in the Latin','not hearkning','some what, or some where','in-powred','the White-nesse','a new depession'):
  for loc,s in blocks.items():
   if key in s:
    a=s.index(key);defer.append((*loc,'extra','unusual reading or word under discussion',s[max(0,a-45):a+len(key)+45]))
 write('r3-flags.tsv','id section block status rationale context',rows)
 write('review-queue.tsv','section block flag reason context',defer)
 write('corrections.tsv','section block R3 R4 evidence',corr)
 write('lexical.tsv','section block R3_offset before after reason',lex)
 write('decisions.tsv','section block R3_offset before after reason',((*loc,i,*v) for loc in blocks for i,v in sorted(plans[loc].items())))
 print('Flags',Counter(r[3] for r in rows),'review',len(defer))
def tests():
 spec=(src/'specification.md').read_text('utf8')
 def sample(s):
  for i,a,b,why in sorted(set(simple(s)),reverse=True):s=s[:i]+b+s[i+len(a):]
  return s
 def pairs(n):
  lines=spec.split('## '+str(n)+'. ')[-1].split('\n## ')[0].splitlines()
  return [line.split('|')[1:3] for line in lines if line.startswith('| ')][1:]
 for n in [37,38,39]:
  for a,b in pairs(n):
   a=a.strip();b=b.strip();assert sample(a)==(b if n==37 else a),(a,b,sample(a))
  print('Test',n,len(pairs(n)))
 p,q=re.findall(r'^> (The [^\n]+)',spec.split('## 40. ')[-1],re.M)[:2]
 # The book already has sentence case in R3. Only the synthetic paragraph needs the case pass.
 p=re.sub(r'\b[A-Z]\w*',lambda m:m[0] if not m.start() or p[m.start()-2:m.start()]=='. ' else m[0].lower(),p)
 assert sample(p)==q,sample(p)
 print('Paragraph passed')
def verify():
 with ZipFile(out/'Leviathan-r4.epub') as z:
  assert z.testzip() is None
  roots={f:ET.fromstring(z.read(f)) for f in z.namelist() if f.endswith('.xhtml')}
  counts=Counter(tag(x) for root in roots.values() for x in root.iter());print(counts)
  assert not set(counts)&set('i b emulated big small br hr font center u strong div'.split())
  for root in roots.values():
   for x in root.iter():
    assert 'style' not in x.attrib
    if tag(x)=='span':assert x.get('lang')=='la'
    if tag(x)=='q':assert not re.search('[“”]',spoken(x))
  ids={f:{x.get('id'):x for x in root.iter() if x.get('id')} for f,root in roots.items()}
  for f,root in roots.items():
   assert len(ids[f])==sum(bool(x.get('id')) for x in root.iter())
   assert set(ids[f])=={x.get('id') for x in et[f[:-6]].iter() if x.get('id')}
  for (k,n),v in new.items():
   x=ids[k+'.xhtml']['b'+str(n)]
   assert extract(x)==v,(k,n)
  links=roots['contents.xhtml'].findall('.//{*}a')
  for a in links:
   f,_,frag=a.get('href').partition('#')
   assert f in roots and (not frag or frag in ids[f])
   if frag:assert extract(ids[f][frag].find('{*}h2'))==a.text
  assert len(links)==726 and counts['h2']==671
  print('Verified',len(links),'links and',len(new),'blocks')
 for name,old in [('revision-diff',blocks),('word-diff',orig)]:
  back=new.copy()
  for k,n,i,j,u,v,*_ in reversed(readrows(out/(name+'.tsv'))):
   loc=k,int(n);s=back[loc];j=int(j);assert s[j:j+len(v)]==v
   back[loc]=s[:j]+u+s[j+len(v):]
  assert back==old
 print('Both inverse diffs passed')
if __name__=='__main__':
 tests();audit();publish();review(new);verify()


