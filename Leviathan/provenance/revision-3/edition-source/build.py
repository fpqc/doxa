from process import *
from difflib import SequenceMatcher
from hashlib import sha256
from copy import deepcopy
from collections import Counter
esc=html.escape
def write(path,cols,items):
 with (out/path).open('w',encoding='utf8',newline='') as f:
  writer=csv.writer(f,delimiter='\t',lineterminator='\n')
  writer.writerow(cols.split());writer.writerows(items)
def stream(t):return re.findall(r"\w+|[^\w\s]",t)
def lexical(t):return re.findall(r'\w+',t.lower())
def bodytext(x):return norm(''.join(x.itertext()))
def audit(new):
 # Independently compare lexical sequences, not the diff rendering. Only these classes can change tokens.
 approved=dict(brit,**modern)
 approved.update({a.lower():b.lower() for a,b in typos.items()})
 approved.update(humane='human',streight='straight',assoon='as soon',assoone='as soon',herods='herod s',miriams='miriam s',romes='rome s',sheeps='sheep s',peoples='people s',mens='men s',actors='actor s')
 changes=[];records=[];flags=[];words=Counter()
 for loc,t in new.items():
  s=blocks[loc];k,n=loc
  a=lexical(s);b=lexical(t)
  assert re.findall(r'\d+',s)==re.findall(r'\d+',t)
  if a!=b:
   for op,i,j,u,v in SequenceMatcher(None,a,b,autojunk=False).get_opcodes():
    if op=='equal':continue
    left=' '.join(a[i:j]);right=' '.join(b[u:v])
    context=' '.join(a[max(0,i-7):j+7])
    if left in ('me thinks','every where','any where','to morrow','to morrows','to day','what soever'):
     expected=left.replace(' ','').replace('morrows','morrow s');code='COMP'
    elif left=='then':expected='than';code='ORTH-C'
    elif left=='c' and re.search(r'&c\b',s,re.I):expected='etc';code='ABBR'
    else:
     expected=' '.join(approved.get(w,w) for w in a[i:j])
     code='CORR' if left in {w.lower() for w in typos} else 'ORTH-C' if left in ('humane','streight','mens','herods','miriams','romes','sheeps','peoples','actors','therefor','sais') else 'COMP' if ' ' in right and len(a[i:j])==1 else 'ORTH'
    assert expected==right,(loc,left,right,expected,context)
    words[left,right,code]+=1
    changes.append((k,n,i+1,left,right,code,context))
  if 'Mark 13..26.' in s:records.append((*loc,'Mark 13..26.', 'Mark 13:26.', 'E · duplicated stop','The two adjacent stops separate chapter and verse. Both numbers remain intact.','high','accepted'))
  if loc in quotes:
   f,g,why=quotes[loc];records.append((*loc,f,g,'E · quotation boundary',why,'high','accepted'))
  for f,g in typos.items():
   if re.search(r'\b'+f+r'\b',s):records.append((*loc,f,g,'E · malformed spelling',proofs[f],'high','accepted'))
  for m in re.finditer(r'\b(?:depession|exorted|entended|other then Preachers|the other in animal motion|compleasance|romants|substract\w*|fiftly|sixtly|ministery|oftner|wandring|threatning\w*)\b',s,re.I):
   flags.append((*loc,'FLAG','lexical or prosodic ambiguity',s[max(0,m.start()-38):m.end()+38]))
   if m[0].lower() in ('depession','exorted','entended','other then preachers','the other in animal motion'):
    records.append((*loc,m[0],m[0],'FLAG · unusual reading','No unique emendation established. Retain wording.','unresolved','deferred'))
  if loc!=('ch09',6):assert s.count('(')==s.count(')') and t.count('(')==t.count(')')
  if loc not in (('ch38',35),('ch38',39)):assert t.count('“')==t.count('”'),loc
  for expr in [r'\b(?:hath|doth|heareth|doeth|saith|wilt|dost|shalt|ye|thou|thee|thy|thine|hast|wast|art|whence|wherefore|whatsoever|whereof|therein|whereby|whosoever)\b',r'\b(?:no|not|never|nor|neither|both|every|each|whether|either|all|only|unless|shall|must|may|should|would|could|might|and|or|but|if|yet|lest)\b']:
   assert re.findall(expr,s.lower().replace('wherof','whereof').replace('every where','everywhere').replace('what soever','whatsoever').replace('in al things','in all things'))==re.findall(expr,t.lower()),(loc,expr)
  assert [brit.get(w,w) for w in a if w.endswith('eth')]==[w for w in b if w.endswith('eth')],loc
  if nodes[loc].get('class')!='taxonomy':
   for m in re.finditer(r'\b(?:[\w’]+, (?:is|are|was|were|hath|doth|may|must|can)\b|(?:more|less|rather|other|longer|otherwise) then\b|\w+; (?:because|unless|though|which)\b)',t):
    flags.append((*loc,'FLAG','possible boundary to inspect',t[max(0,m.start()-40):m.end()+40]))
 assert len([r for r in records if r[-1]=='accepted'])==21
 write('corrections.tsv','section block source repair_or_anchor class rationale confidence decision',records)
 write('lexical.tsv','section block word R2_lower R3_lower kind R2_context',changes)
 write('review-queue.tsv','section block class reason context',flags)
 print('Lexical groups',len(changes),'correction decisions',len(records),'review candidates',len(flags),Counter(r[5] for r in changes))
def markup(el,t,loc):
 # A language span identifies language for speech and styling. Only known phrases are tagged.
 cursor=0;el.text=''
 terms={'jus','lex','civitas','jus naturale','lex naturalis','salus populi','nosce teipsum','de jure divino','philosophia prima','jure divino','de facto','in foro interno','in foro externo','foro externo','foro interno','ex judais','summum bonum','meum et tuum','de cive','jure civili','lex civilis','jus civile','ratio','reminiscentia','ratiocinatio','rationes','concio','pulchrum','turpe','jucundum','molestum','bonum','voluntas','volitio','nunc-stans','hic-stans','finis ultimus','sacerdotium','salus','infernus','in ordine ad spiritualia','parlamentum','civitatis','providentia','prudentia','versutia','sapientia','solertia','summum','fidejussores','peculium','imperium','meum','tuum','civili','crimen','fidejussores','consilium','considium','regnum','libertatis','de jure','personas','remuneratio','jure naturali','spiritus','excommunicationis'}
 for m in latin.finditer(t):
  if m[0].lower() not in terms:continue
  if len(el):el[-1].tail=t[cursor:m.start()]
  else:el.text=t[:m.start()]
  y=ET.SubElement(el,'{http://www.w3.org/1999/xhtml}span',{'{http://www.w3.org/XML/1998/namespace}lang':'la','lang':'la'})
  y.text=m[0];cursor=m.end()
 if len(el):el[-1].tail=t[cursor:]
 else:el.text=t
def publish(new):
 ET.register_namespace('','http://www.w3.org/1999/xhtml')
 ET.register_namespace('epub','http://www.idpf.org/2007/ops')
 content=data.copy();struct=[];labels={}
 for loc,x in nodes.items():
  k,n=loc;t=new[loc];x.set('id','b'+str(n))
  if tag(x)=='blockquote':assert t==text(x);continue
  if x.get('class')=='taxonomy':assert t==outline(x,False);continue
  if tag(x)=='h2':
   x.set('class','summary');struct.append((k,n,'STRUCT','marginal summary',t))
  if len(x):raise AssertionError(loc)
  markup(x,t,loc)
  assert bodytext(x)==t,loc
 for k in order:
  root=et[k];head=root.find('.//{*}h1')
  label=bodytext(head)
  if k.startswith('ch'):label=new[k,1]+' '+label
  if k=='dedication':label='Dedication'
  root.find('.//{*}title').text=label;labels[k+'.xhtml']=label
  for el in root.findall('.//{*}section'):
   if el.get('id','').startswith('s'):
    y=el.find('{*}h2')
    if y is not None:
     labels[k+'.xhtml#'+el.get('id')]=bodytext(y);el.set('aria-labelledby',y.get('id'))
  if k=='ch38':
   root0=next(el for el in root.iter() if nodes[k,35] in el)
   idx=list(root0).index(nodes[k,35])
   q=ET.Element('{http://www.w3.org/1999/xhtml}blockquote')
   for n in range(35,40):root0.remove(nodes[k,n]);q.append(nodes[k,n])
   root0.insert(idx,q)
  if k=='ch09':
   for el in root.findall('.//{*}dfn'):el.set('class','discipline')
  content[k+'.xhtml']=ET.tostring(root,encoding='unicode')
 nav=et['contents']
 for a in nav.findall('.//{*}a'):
  if a.get('href') in labels:a.text=labels[a.get('href')]
 content['contents.xhtml']=ET.tostring(nav,encoding='unicode')
 content['book.css']=(src/'book.css').read_text('utf8')
 content['book.opf']=content['book.opf'].replace('bda28cee-556d-49f7-95b8-d01cff4bf0d6','420cf331-50e4-4463-91b2-735b0307a647').replace('Second reading edition with modernised spelling and reconstructed navigation.','Third reading edition. British spelling, modern sentence case and revised punctuation. Historical grammar retained.')
 with ZipFile(out/'Leviathan-r3.epub','w') as z:
  for f,v in content.items():
   a=ZipInfo(f,(2026,12,20,0,0,0));a.compress_type=ZIP_STORED if f=='mimetype' else ZIP_DEFLATED
   z.writestr(a,v)
 write('summaries.tsv','section block class role text',struct)
 with ZipFile(out/'Leviathan-r3.epub') as z:
  assert z.testzip() is None
  roots={f:ET.fromstring(z.read(f)) for f in z.namelist() if f.endswith('.xhtml')}
  ids={f:{q.get('id'):q for q in root.iter() if q.get('id')} for f,root in roots.items()}
  for (k,n),v in new.items():
   x=ids[k+'.xhtml']['b'+str(n)]
   assert (text(x) if tag(x) in ('section','blockquote') else bodytext(x))==v,(k,n)
  links=roots['contents.xhtml'].findall('.//{*}a')
  for a in links:
   f,_,frag=a.get('href').partition('#')
   assert f in roots and (not frag or frag in ids[f])
  assert len(links)==726 and len(struct)==671
 print('Verified',len(links),'links and',len(struct),'summaries')
if __name__=='__main__':
 from tests import trial
 trial()
 if '--cache' in sys.argv:new=dict(zip(blocks,json.loads((tmp/'results.json').read_text('utf8')),strict=True))
 else:new={loc:run(s,loc) for loc,s in blocks.items()}
 audit(new);publish(new)



