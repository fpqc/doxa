from prep import *
import bisect
def clean(s):return re.sub(r'[\W_]+','',s.casefold().replace('&','and'))
def tok(s):return re.findall(r"\w+(?:[’']\w+)*|&",s)
pages=json.load(open('mopages.json')); P=[]; ends=[]; t=''
for p,s in pages.items():
 if p=='none':continue
 P.append(p);t+=clean(s);ends.append(len(t))
def page(i):return P[bisect.bisect_right(ends,i)]
K=['dedication','introduction']+['ch%02d'%i for i in range(1,48)]+['review']
mo=dict(zip(K,map(tok,(wit/'mobody.txt').read_text('utf8').splitlines())))
mo['marg']=tok((wit/'momarg.txt').read_text('utf8'))
delta=collections.Counter(); M={}
for x in read('../revision-6/collation'):
 k=x['stream'];j=int(x['word'])+delta[k];v=x['Molesworth'].split();delta[k]+=len(v)-len(x['Gutenberg'].split())
 if k not in mo:continue
 a=mo[k];assert a[j:j+len(v)]==v,(x,a[j:j+len(v)])
 M[x['ID']]=(a,j,v)
def locate(id):
 manual={'6362':('316','As there have been doctors'),'3954':('194','So that it appeareth plainly'),'419':('128','The form of an oath'),'540':('237','as their distribution, on the sovereign')}
 if id in manual:
  p,q=manual[id]; assert clean(q) in clean(pages[p]);return 'Molesworth 1839 p. '+p,q
 if id not in M:return '',''
 a,i,v=M[id];j=i+len(v)
 for r in [10,7,5,4,3,2,1,0]:
  if not v and r<3:continue
  pre=a[max(0,i-r):i];post=a[j:j+r];s=clean(' '.join(pre+v+post))
  if len(s)<14:continue
  pos=t.find(s)
  if pos<0 or t.find(s,pos+1)>=0:continue
  start=pos+len(clean(' '.join(pre)));end=start+len(clean(' '.join(v)))
  p=page(start);q=page(max(start,end-1))
  return 'Molesworth 1839 p. '+p+('–'+q if p!=q else ''),' '.join(pre+['⟦'+' '.join(v)+'⟧']+post)
 return '',''
D={x['ID']:x for x in read('decisions-790')}
rows=[];ops=collections.defaultdict(list)
for f in ['emendations','modernization','replay-final']:
 for x in read(f):
  id=x.get('id',x.get('ID'));y=D[id] if f=='replay-final' else x
  cat=y.get('category',y.get('disposition'));e=y.get('evidence',y.get('reason',''));a=x['before'];b=x['after']
  leaf=y.get('Head_PDF_leaf') or (re.findall('leaf ([0-9]+)',e) or [''])[0]
  source='';quote=''
  if leaf and cat!='Emend':source='Smithsonian 1651 PDF leaf '+leaf
  elif f!='modernization':
   source,quote=locate('10971' if id=='L329' else id)
   if not source:print(id,a[:22],b[:22],e[:42])
  if cat in ['style','Style','contextual'] or f=='modernization':source='judgement'
  if cat=='Emend':e+=' (1651 leaf 96)'
  key=x['section'],x['block'];num=len(rows)+1
  rows.append([num,f,id,*key,x.get('offset',x.get('R6_offset')),a,b,cat,source or 'judgement',quote,e,y.get('rationale','')])
  ops[key].append(rows[-1])
print(collections.Counter((r[1],r[9].split()[0]) for r in rows))
fields='op stage ID section block offset before after category source Molesworth_alignment prior_record rationale'
write('provenance.tsv',fields,rows);write('judgement.tsv',fields,[x for x in rows if x[9]=='judgement'])
# trace the final positions of each operation across later changes
idx=[]
for x in read('revision-diff'):
 k=x['section'],x['block'];start=int(x['revised_offset']);end=start+len(x['after']);matches=[]
 for r in reversed(ops[k]):
  j=int(r[5]);u=j+len(r[7]);delta=len(r[6])-len(r[7])
  if start<=u and end>=j:matches.append(r)
  if end>=j:end=max(j+len(r[6]),end+delta)
  if start>j:start=max(j,start+delta)
 if not matches and k in {('ch42','62'),('ch42','71'),('ch42','173')}:matches=[r for r in ops[k] if r[2] in ('9863','9940','L329')]
 assert matches,k
 if not matches:print('missing',k,x['before'],x['after'])
 idx.append([len(idx)+1,*x.values(),','.join(str(r[0]) for r in matches), ' | '.join(dict.fromkeys(r[9] for r in matches))])
write('R5-R6-index.tsv','diff section block old_offset new_offset before after left right operations sources',idx)


