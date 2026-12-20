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
 terms=[a for a in terms if a in t]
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


