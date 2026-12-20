from markup import *
from review import *
def get(root,id):return root.find(".//*[@id='%s']"%id)
def parent(root,x):return next(y for y in root.iter() if x in y)
def words(root,l):
 k,n=l;x=get(root,'b'+str(n))
 if l==('ch24',3) or l in [('ch15',63),('ch22',25),('ch17',13),('ch32',3),('ch43',40),('ch44',33)]:return norm(x.text)
 if l in headers or l in breaks:
  return extract(x)+' '+extract(get(root,'continuation'+str(n)))
 if l in [('ch10',43),('ch10',51)]:
  return extract(x)+' '+extract(get(root,'rest'+str(n)))
 return extract(x)
def languages(x):
 phrases=['Infernus','Inferi','definitivè','circumscriptivè']+sorted(set(greek.values()),key=len,reverse=True)+['χειροτονήσαντες αὐτοῖς πρεσβυτέρους κατ’ ἐκκλησίαν','credo in','credo illi','fido illi','quod tibi fieri non vis, alteri ne feceris','volo hoc tuum esse cras','cras dabo','ex Judæis','Sint vobis omnibus clericis & laicis libri venerandi','unum necessarium','πιστεύω αὐτῷ','πιστεύω εἰς']
 for r in list(x.iter()):
  if r.get('lang'):continue
  for child in [None,*list(r)]:
   v=r.text if child is None else child.tail
   if not v:continue
   ms=list(re.finditer('|'.join(map(re.escape,phrases)),v))
   for m in reversed(ms):
    lang='grc' if m[0] in greek.values() or m[0].startswith(('π','χ')) else 'la'
    w=ET.Element(ns+'span',{'lang':lang,'{http://www.w3.org/XML/1998/namespace}lang':lang});w.text=m[0];w.tail=v[m.end():];v=v[:m.start()]
    if child is None:r.text=v;r.insert(0,w)
    else:child.tail=v;r.insert(list(r).index(child)+1,w)
def apparatus(root,k):
 entries={v[1]:i for i,v in notes.items() if v[0]==k}
 if not entries:return
 ep='{http://www.idpf.org/2007/ops}type'
 found=[]
 for r in list(root.iter()):
  for child in [None,*list(r)]:
   v=r.text if child is None else child.tail
   if not v:continue
   for m in reversed(list(re.finditer(r'\[\d+\]',v))):
    i=entries[m[0]];found.append(i)
    w=ET.Element(ns+'a',{'href':'#note'+str(i),'id':'ref'+str(i),ep:'noteref','role':'doc-noteref','aria-label':'Note '+m[0][1:-1],'class':'noteref'})
    w.text=m[0];w.tail=v[m.end():];v=v[:m.start()]
    if child is None:r.text=v;r.insert(0,w)
    else:child.tail=v;r.insert(list(r).index(child)+1,w)
 assert sorted(found)==sorted(entries.values()),(k,found,entries)
 box=ET.SubElement(root.find(ns+'body'),ns+'section',{'class':'marginal','aria-labelledby':'marginal-title'})
 ET.SubElement(box,ns+'h2',{'id':'marginal-title'}).text='Marginal references'
 for i in entries.values():
  _,marker,c,info=notes[i]
  side=ET.SubElement(box,ns+'aside',{'id':'note'+str(i),ep:'footnote','role':'doc-footnote'})
  p=ET.SubElement(side,ns+'p')
  a=ET.SubElement(p,ns+'a',{'href':'#ref'+str(i),'role':'doc-backlink','aria-label':'Return to reference '+marker[1:-1]})
  a.text=marker;a.tail=' '+c.rstrip('.')+'.'
  if info:ET.SubElement(p,ns+'span',{'class':'editor'}).text=' '+info
def publish():
 ET.register_namespace('',ns[1:-1]);ET.register_namespace('epub','http://www.idpf.org/2007/ops')
 content=data.copy();nav=et['contents']
 for l,s in B.items():
  if s==blocks[l]:continue
  k,n=l;x=nodes[l]
  if l in headers:
   h=extract(x);assert s.startswith(h+' ');s=s[len(h)+1:];x=get(et[k],'continuation'+str(n))
  if l==('ch38',13):x[0].text=x[0].text.replace('tantem tendítque','tantum tenditque')
  else:
   if l==('ch14',33):
    for y in x.iter(ns+'span'):
     if y.text=='tuum':y.text='volo hoc tuum esse cras'
   mark(x,s,l)
   languages(x)
  assert extract(x)==s,l
 for l,h in {**breaks,**{(k,n):B[k,n] for k,n in [('ch16',3),('ch24',3),('ch27',3),('ch29',3),('ch32',3),('ch30',18),('ch46',9)]}}.items():
  k,n=l;root=et[k];x=nodes[l];par=parent(root,x)
  if l in [('ch15',64),('ch22',26),('ch43',41),('ch44',34)]:
   a=nodes[k,n-1];a.text+=' '
   ET.SubElement(a,ns+'span',{'id':x.get('id')}).text=h
   x.set('id','continuation'+str(n));x.text=x.text[len(h)+1:]
   continue
  ident='summary'+str(n)
  wrap=ET.Element(ns+'section',{'id':ident,'aria-labelledby':x.get('id')})
  if n==3:
   par.insert(list(par).index(x),wrap)
   anchor=next(a for a in nav.iter(ns+'a') if a.get('href')==k+'.xhtml')
   ol=parent(nav,anchor).find(ns+'ol');pos=0
  else:
   host=parent(root,par);host.insert(list(host).index(par)+1,wrap)
   anchor=next(a for a in nav.iter(ns+'a') if a.get('href')==k+'.xhtml#'+par.get('id'))
   li=parent(nav,anchor);ol=parent(nav,li);pos=list(ol).index(li)+1
  li=ET.Element(ns+'li');ol.insert(pos,li);ET.SubElement(li,ns+'a',{'href':k+'.xhtml#'+ident})
  y=ET.SubElement(wrap,ns+'h2',{'id':x.get('id'),'class':'summary'});y.text=h
  if n==3:
   par.remove(x)
   if k in ('ch24','ch32'):
    a=nodes[k,4];par.remove(a);y.text+=' ';a.tag=ns+'span';y.append(a)
   for a in list(par)[list(par).index(wrap)+1:]:
    if tag(a)=='section':break
    par.remove(a);wrap.append(a)
  else:
   if l in breaks:
    x.set('id','continuation'+str(n));assert x.text.startswith(h+' '),l;x.text=x.text[len(h)+1:]
   for a in list(par)[list(par).index(x):]:
    par.remove(a)
    if l in breaks or a!=x:wrap.append(a)
 root=et['ch17'];x=nodes['ch17',13];y=nodes['ch17',14];a=parent(root,x);b=parent(root,y)
 x.text+=' ';b.remove(y);y.tag=ns+'span';y.attrib.pop('class',None);x.append(y)
 for q in list(b):b.remove(q);a.append(q)
 parent(root,b).remove(b)
 anchor=next(q for q in nav.iter(ns+'a') if q.get('href')=='ch17.xhtml#'+b.get('id'))
 li=parent(nav,anchor);parent(nav,li).remove(li)
 ET.SubElement(x,ns+'span',{'id':b.get('id')})
 for n,cut in [(43,'Dominion and victory'),(51,'Nor does it alter')]:
  x=nodes['ch10',n];par=parent(et['ch10'],x)
  y=ET.Element(ns+'p',{'id':'rest'+str(n)});par.insert(list(par).index(x)+1,y)
  s=B['ch10',n];i=s.index(cut);y.text=s[i:];y.extend(list(x));x[:]=[];x.text=s[:i].strip()
  if len(y):y.text=s[i:s.index('“',i)]
 x=nodes['ch09',6]
 y=next(z for z in x.iter(ns+'dfn') if z.text=='Engineers')
 a=parent(x,y);assert a.text.endswith('science of ');a.text=a.text[:-11];y.text='science of Engineers'
 for k in order:
  for sec in et[k].iter(ns+'section'):
   h=sec.find(ns+'h2')
   if h is not None and sec.get('class')!='marginal':
    href=k+'.xhtml#'+sec.get('id')
    next(a for a in nav.iter(ns+'a') if a.get('href')==href).text=extract(h)
  apparatus(et[k],k)
  content[k+'.xhtml']=ET.tostring(et[k],encoding='unicode')
 for l,s in B.items():
  t=words(et[l[0]],l);assert s==t,(l,s[:90],t[:90])
 content['contents.xhtml']=ET.tostring(nav,encoding='unicode').replace('Transcriber’s notes','Editorial and transcription notes')
 intro="""<h1>About this edition</h1><p>This sixth reading edition begins with the text prepared by Edward White and David Widger for Project Gutenberg, ebook 3207. We compared the dedication, introduction, four parts and concluding review with the Oxford Clarendon text first published in 1909 and the third volume of Sir William Molesworth’s <cite>English Works</cite> (1839). The Smithsonian Libraries copy of the 1651 Head issue supplied the primary evidence for disputed passages.</p><h2>Restoring the text</h2><p>Repeated words sometimes led a transcriber to skip from one phrase to the next. In Chapter III, for example, the discussion of infinite magnitude now continues through swiftness, time, force and power. We restored such passages where historical evidence supports them. Some uncertain readings remain. This is a reading edition with selected checks against print, not a diplomatic transcription.</p><h2>Reading Hobbes</h2><p>We modernise spelling and word division while retaining historical grammar, vocabulary and inflections. Capitals and punctuation help trace the argument. Marginal summaries appear as headings, and the linked notes headed “Marginal references” preserve citations checked in the margins of the 1651 Head printing. Follow a note number back to the passage. Other citations remain in the text. In Chapter XX the two references to Colossians follow the order printed in the margin. Quotations follow Hobbes’s wording. Greek examples use expanded ligatures and editorial accents. Some readings remain in transliteration. In Chapter XV, “so long as a man” follows Molesworth where the first printing lacks “as” and the electronic source lacks “a”. In Chapter XXXVIII the reference to chapter 65 follows the first printing, though the passage appears to belong to Isaiah 66. In Chapter XLII, the printed reference to Chapter XIII stands, though the discussion of persons is in Chapter XVI.</p><h2>From the Gutenberg transcription</h2><p>The following historical account describes the electronic source. Its remarks about capital letters, punctuation and plain text refer to that earlier transcription.</p>"""
 content['notes.xhtml']=content['notes.xhtml'].replace('Transcriber’s notes','Editorial and transcription notes').replace('<h1>TRANSCRIBER’S NOTES ON THE E-TEXT:</h1>',intro+'<h3>Transcriber’s notes on the e-text</h3>')
 content['book.opf']=content['book.opf'].replace('c0ccd301-bd15-42a1-8177-ac45d18be474','9ddfea2c-d174-44b3-848e-2bd5cf355559').replace('1651. Fifth reading edition, punctuation review.','Sixth reading edition (R6, second review). Text restored with reference to the 1651 Head issue and historical editions.').replace('</dc:source>','</dc:source><dc:source>https://library.si.edu/digital-library/book/leviathan00hobba</dc:source>')
 content['book.css']=Path('book.css').read_text('utf8')
 with ZipFile(out/'Leviathan-r6-final.epub','w') as z:
  for f,v in content.items():
   a=ZipInfo(f,(2026,12,20,0,0,0));a.compress_type=ZIP_STORED if f=='mimetype' else ZIP_DEFLATED
   z.writestr(a,v)
if __name__=='__main__':publish()



