from edit import *
ns='{http://www.w3.org/1999/xhtml}'
def spoken(x):
 val=x.text or ''
 for y in x:
  w=spoken(y)
  if tag(y)=='q':w='“'+w+'”'
  val+=w+(y.tail or '')
 return val
def extract(x):
 if tag(x) in ('section','blockquote'):return text(x) if x.get('class')!='passage' else norm(' '.join(spoken(y) for y in x))
 return norm(spoken(x))
def inline(x,t,terms,df=False):
 def append(v):
  if len(x):x[-1].tail=(x[-1].tail or '')+v
  else:x.text=(x.text or '')+v
 if df:
  x.set('class','definition');term,t=t.split('— ',1)
  for j,name in enumerate(re.split('([,;] )',term)):
   if j%2:append(name)
   else:ET.SubElement(x,ns+'dfn').text=name
  append('— ')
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
 terms=[a.text for a in x.findall('{*}span')]
 assert len(x)==len(terms)
 x[:]=[];x.text=''
 if k=='ch28' and n==4:
  x.tag=ns+'blockquote';ET.SubElement(x,ns+'p').text=t
 elif k=='ch38' and 35<=n<=39:x.text=t
 elif k.startswith('ch') and (int(k[2:]),n) in display:
  m=re.search('“[^“”]{260,}”',t);assert m and tag(x)=='p',loc
  x.tag=ns+'section';x.set('class','passage')
  inline(ET.SubElement(x,ns+'p'),t[:m.start()].strip(),terms)
  quote=ET.SubElement(x,ns+'blockquote')
  paragraph=ET.SubElement(quote,ns+'p')
  inline(paragraph,m[0][1:-1],terms)
  paragraph.text='“'+paragraph.text
  if len(paragraph):paragraph[-1].tail=(paragraph[-1].tail or '')+'”'
  else:paragraph.text+='”'
  if t[m.end():].strip():inline(ET.SubElement(x,ns+'p'),t[m.end():].strip(),terms)
 else:inline(x,t,terms,k=='ch06' and '— ' in t)
 assert not terms,(loc,terms)

def publish():
 ET.register_namespace('','http://www.w3.org/1999/xhtml')
 ET.register_namespace('epub','http://www.idpf.org/2007/ops')
 content=data.copy();labels={}
 for loc,x in nodes.items():
  if tag(x) not in ('section','blockquote'):mark(x,new[loc],loc)
  assert extract(x)==new[loc],(loc,extract(x)[:160])
 for k in order:
  root=et[k];label=extract(root.find('.//{*}h1'))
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
 content['book.opf']=content['book.opf'].replace('420cf331-50e4-4463-91b2-735b0307a647','e51d9279-41db-4f70-bc93-4fb5c62e1a1c').replace('Third reading edition','Fourth reading edition')
 with ZipFile(out/'Leviathan-r4.epub','w') as z:
  for f,v in content.items():
   a=ZipInfo(f,(2026,12,20,0,0,0));a.compress_type=ZIP_STORED if f=='mimetype' else ZIP_DEFLATED
   z.writestr(a,v)
if __name__=='__main__':publish()


