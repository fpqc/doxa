from edit import *
def inline(x,t,terms,df=False):
 def append(v):
  if len(x):x[-1].tail=(x[-1].tail or '')+v
  else:x.text=(x.text or '')+v
 if df:
  x.set('class','definition');term,t=t.split('—',1)
  for j,name in enumerate(re.split('([,;] )',term)):
   if j%2:append(name)
   else:ET.SubElement(x,ns+'dfn').text=name
  append('—')
 x.text=x.text or ''
 while t:
  if t.startswith('“'):
   end=t.index('”')
   inline(ET.SubElement(x,ns+'q'),t[1:end],terms)
   t=t[end+1:]
  elif terms and t.startswith(terms[0]) and re.match(re.escape(terms[0])+r'(?!\w)',t):
   a=terms.pop(0);ET.SubElement(x,ns+'span',{'{http://www.w3.org/XML/1998/namespace}lang':'la','lang':'la'}).text=a;t=t[len(a):]
  else:
   z=re.match(r'[\w’]+|.',t)[0];append(z);t=t[len(z):]
display={(14,14),(20,28),(22,54),(26,6),(36,21),(38,9),(42,22),(42,36),(42,84),(42,174),(42,176),(42,179),(43,31),(43,32),(44,59),(46,4)}
def mark(x,t,loc):
 k,n=loc
 terms=[a.text for a in x.findall('.//{*}span')]
 if loc in blocked:return
 x[:]=[];x.text=''
 if k=='ch28' and n==4:
  x.tag=ns+'blockquote';ET.SubElement(x,ns+'p').text=t
 elif k=='ch38' and 35<=n<=39:x.text=t
 elif k.startswith('ch') and (int(k[2:]),n) in display:
  m=re.search('“[^“”]{260,}”',t);assert m and tag(x)=='section',loc
  x.tag=ns+'section';x.set('class','passage')
  inline(ET.SubElement(x,ns+'p'),t[:m.start()].strip(),terms)
  quote=ET.SubElement(x,ns+'blockquote')
  paragraph=ET.SubElement(quote,ns+'p')
  inline(paragraph,m[0][1:-1],terms)
  paragraph.text='“'+paragraph.text
  if len(paragraph):paragraph[-1].tail=(paragraph[-1].tail or '')+'”'
  else:paragraph.text+='”'
  if t[m.end():].strip():inline(ET.SubElement(x,ns+'p'),t[m.end():].strip(),terms)
 else:inline(x,t,terms,k=='ch06' and x.get('class')=='definition')
 assert not terms,(loc,terms)

def restore(k,root,nav):
 for loc,size in headers.items():
  if loc[0]!=k:continue
  h=nodes[loc]
  parent=next(e for e in root.iter() if h in e)
  host=next(e for e in root.iter() if parent in e)
  idx=list(parent).index(h)
  tail=list(parent)[idx+1:]
  target=parent.get('id')+'a'
  part=ET.Element(ns+'section',{'id':target,'aria-labelledby':h.get('id')})
  host.insert(list(host).index(parent)+1,part)
  parent.remove(h)
  assert len(h.text)>=size+1;children=list(h);lead=h.text[size+1:];h[:]=[]
  h.tag=ns+'h2';h.set('class','summary');h.text=new[loc][:size];part.append(h)
  p=ET.SubElement(part,ns+'p',{'id':'continuation'+str(loc[1])})
  t=new[loc][size+1:]
  p.text=lead;p.extend(children);assert extract(p)==t
  for el in tail:parent.remove(el);part.append(el)
  anchor=next(a for a in nav.iter(ns+'a') if a.get('href')==k+'.xhtml#'+parent.get('id'))
  li=next(e for e in nav.iter(ns+'li') if anchor in e)
  ol=next(e for e in nav.iter(ns+'ol') if li in e)
  item=ET.Element(ns+'li');ol.insert(list(ol).index(li)+1,item)
  ET.SubElement(item,ns+'a',{'href':k+'.xhtml#'+target}).text=h.text
def canonical(root,loc):
 node=root.find(".//*[@id='b%d']"%loc[1])
 t=extract(node)
 if loc in headers:t+=' '+extract(root.find(".//*[@id='continuation%d']"%loc[1]))
 return t
def publish():
 ET.register_namespace('','http://www.w3.org/1999/xhtml')
 ET.register_namespace('epub','http://www.idpf.org/2007/ops')
 content=data.copy();labels={}
 for loc,x in nodes.items():
  if loc not in blocked:mark(x,new[loc],loc)
  assert extract(x)==new[loc],(loc,extract(x)[:160])
 for k in order:
  root=et[k];restore(k,root,et['contents']);label=extract(root.find('.//{*}h1'))
  if k.startswith('ch'):label=new[k,1]+' '+label
  if k=='dedication':label='Dedication'
  root.find('.//{*}title').text=label;labels[k+'.xhtml']=label
  for el in root.findall('.//{*}section'):
   if el.get('id','').startswith('s'):
    y=el.find('{*}h2')
    if y is not None:labels[k+'.xhtml#'+el.get('id')]=extract(y)
  content[k+'.xhtml']=ET.tostring(root,encoding='unicode')
 nav=et['contents']
 for a in nav.findall('.//{*}a'):
  if a.get('href') in labels:a.text=labels[a.get('href')]
 content['contents.xhtml']=ET.tostring(nav,encoding='unicode')
 content['book.css']=(src/'book.css').read_text('utf8')
 content['book.opf']=content['book.opf'].replace('e51d9279-41db-4f70-bc93-4fb5c62e1a1c','c0ccd301-bd15-42a1-8177-ac45d18be474').replace('Fourth reading edition','Fifth reading edition, punctuation review')
 with ZipFile(out/'Leviathan-r5.epub','w') as z:
  for f,v in content.items():
   a=ZipInfo(f,(2026,12,20,0,0,0));a.compress_type=ZIP_STORED if f=='mimetype' else ZIP_DEFLATED
   z.writestr(a,v)
if __name__=='__main__':publish()




