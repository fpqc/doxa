from rules import *
import rules
def record(s):return rules.record(s,key)
def page(k,title,html,typ='chapter',region='bodymatter'):
 titles[k]=title;order.append(k)
 content[k+'.xhtml']=f'''<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="en-GB" lang="en-GB"><head><title>{esc(title)}</title><link rel="stylesheet" href="book.css" type="text/css"/></head><body epub:type="{region}"><section epub:type="{typ}">{html}</section></body></html>'''
key='title'
title=docs[0].findall('.//h4')
sub=txt(title[0]).split(' ',1)[1]
page(key,'Leviathan','<header class="title"><h1>'+record('LEVIATHAN')+'</h1><p epub:type="subtitle">'+record(sub)+'</p></header><p class="author">'+record('Thomas Hobbes of Malmesbury')+'</p><footer>'+record(txt(title[1])[len('Thomas Hobbes of Malmesbury '):])+'</footer>','titlepage','frontmatter')
key='dedication'
ps=[record(txt(x)) for x in docs[1].iter('p')]
page(key,'Dedication','<h1>'+ps[0]+'</h1><p class="salute">'+ps[1]+'</p><p>'+ps[2]+'</p><footer>'+''.join('<p>'+p+'</p>' for p in ps[3:])+'</footer>','dedication','frontmatter')
def taxonomy(s):
 s=s.replace('&c\n.','&c .\n')
 r='';level=0
 for line in s.strip('\n').splitlines():
  if not line.strip():continue
  m=re.match(r'\s*([IVX]+\.|[A-Z]\.|\d\.|[a-z]\.|\d\)|[a-z]\)|\d\]|[a-z]\]|[ivx]+\))\s+',line)
  if m:
   d=next(i for i,p in enumerate([r'I\.',r'[A-Z]\.',r'\d\.',r'[a-z]\.',r'\d\)',r'[a-h]\)',r'\d\]',r'[a-z]\]',r'[ivx]+\)'],1) if re.fullmatch(p,m[1]))
   assert d<=level+1,(line,d,level)
   r+=('</li></ol>'*max(level-d,0))+('</li>' if d<=level else '<ol>')+'<li>'+esc(m[1])+' '
   level=d;line=line[m.end():]
  val=esc(edit(line.strip()))
  r+=('<strong>'+val+'</strong>' if line.isupper() else val)+' '
 return r+'</li></ol>'*level
parts={};chapter=0
def finish():
 page(key,name,h+('</section>' if sections[key] else ''),kind)
for i,d in enumerate(docs[3:51],3):
 for x in d.iter():
  if x.tag not in ('h2','h3','p','pre'):continue
  s=txt(x)
  if s.startswith('PART ') and x.tag=='h2':
   key='part'+str(len(parts)+1)
   parts[key]=[]
   page(key,edit(s).title(),'<header class="part"><h1>'+record(s)+'</h1></header>','part')
  elif x.tag=='h2' or s.startswith('CHAPTER XLVII.'):
   if s.startswith('CHAPTER XLVII.'):finish()
   if s.startswith('CHAPTER'):
    chapter+=1;key=f'ch{chapter:02}';parts[list(parts)[-1]].append(key)
    num,topic=s.split('. ',1);kind='chapter'
    name=num.replace('CHAPTER','Chapter')+'. '+re.sub(r"\b(Of|And|The|To|In|By|For|Or|A|From|With|On)\b",lambda m:m[0] if not m.start() else m[0].lower(),edit(topic).title())
    h='<header><p class="number">'+record(num+'.')+'</p><h1>'+record(topic)+'</h1></header>'
   else:
    key='introduction' if i==3 else 'review';kind='introduction' if i==3 else 'conclusion'
    name=s.capitalize();h='<h1>'+record(s)+'</h1>'
   sections[key]=[]
  elif x.tag=='h3':
   items=sections[key]
   if items:h+='</section>'
   anchor='s'+str(len(items)+1); items.append((anchor,unescape(record(s))))
   h+=f'<section id="{anchor}"><h2>'+esc(items[-1][1])+'</h2>'
  elif x.tag=='pre':
   record(s);h+='<section class="taxonomy" aria-label="Classification of knowledge">'+taxonomy(x.text)+'</section>'
  elif x.get('class')=='poem':
   record(s);h+='<blockquote xml:lang="la"><p>'+esc(x.text.strip())+'</p><p>'+esc(x.find('br').tail.strip())+'</p></blockquote>'
  elif key=='introduction' and s.startswith(('First the Matter','Secondly, How','Thirdly, what','Lastly, what')):
   if s.startswith('First'):h+='<ol class="plan">'
   h+='<li>'+record(s)+'</li>'
   if s.startswith('Lastly'):h+='</ol>'
  elif s=='FINIS':h+='<footer>'+record(s)+'</footer>'
  else:h+='<p>'+record(s)+'</p>'
 finish()
assert chapter==47
page('notes','Transcriber’s notes','<h1>TRANSCRIBER’S NOTES ON THE E-TEXT:</h1>'+''.join('<p>'+esc(txt(x))+'</p>' for x in docs[0].find('.//div[@class="mynote"]').iter('p')),'afterword','backmatter')
def link(k):
 label=titles[k]
 if k.startswith('part'):label=label.split('.')[0].upper()+'. '+label.split('. ')[1]
 return '<li><a href="'+k+'.xhtml">'+esc(label)+'</a>'+('<ol hidden="hidden">'+''.join(f'<li><a href="{k}.xhtml#{a}">{esc(t)}</a></li>' for a,t in sections[k])+'</ol>' if sections.get(k) else '')+('</li>' if k not in parts else '<ol>'+''.join(link(z) for z in parts[k])+'</ol></li>')
page('contents','Contents','<nav epub:type="toc"><h1>Contents</h1><ol>'+''.join(link(k) for k in ['dedication','introduction',*parts,'review','notes'])+'</ol></nav>','toc','frontmatter')
order.insert(1,order.pop())
content['book.css']=baseline['book.css']
content['cover.svg']=baseline['cover.svg']
formats={'xhtml':'application/xhtml+xml','css':'text/css','svg':'image/svg+xml'}
manifest=''
for f in content:
 k,ext=f.split('.');prop={'contents':' properties="nav"','cover':' properties="cover-image"'}.get(k,'')
 manifest+=f'<item id="{k}" href="{f}" media-type="{formats[ext]}"{prop}/>'
spine=''.join(f'<itemref idref="{k}"/>' for k in order)
book=out/'Leviathan-r2.epub'
from zipfile import ZipInfo
class ReproZip(ZipFile):
 def writestr(self,f,data,**kwargs):
  z=ZipInfo(f,(2026,12,20,0,0,0));z.compress_type=ZIP_DEFLATED
  super().writestr(z,data,**kwargs)
with ReproZip(book,'w',compression=ZIP_DEFLATED) as z:
 z.writestr('mimetype','application/epub+zip',compress_type=ZIP_STORED)
 z.writestr('META-INF/container.xml','<container xmlns="urn:oasis:names:tc:opendocument:xmlns:container" version="1.0"><rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>')
 z.writestr('book.opf',f'''<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="uid">urn:uuid:bda28cee-556d-49f7-95b8-d01cff4bf0d6</dc:identifier><dc:title>Leviathan</dc:title><dc:creator>Thomas Hobbes</dc:creator><dc:language>en-GB</dc:language><dc:source>https://www.gutenberg.org/ebooks/3207</dc:source><dc:contributor>Edward White and David Widger (source transcription)</dc:contributor><dc:description>1651. Second reading edition with modernised spelling and reconstructed navigation.</dc:description><meta property="dcterms:modified">2026-12-20T00:00:00Z</meta></metadata><manifest>{manifest}</manifest><spine>{spine}</spine></package>''')
 for f,val in content.items():z.writestr(f,val)
def write(f,header,rows):
 with (out/f).open('w',encoding='utf8',newline='') as file:
  writer=csv.writer(file,delimiter='\t',lineterminator='\n');writer.writerow(header.split());writer.writerows(rows)
write('word-diff.tsv','section block word original revised context',changes)
write('spellings.tsv','original revised occurrences review example',[(a,b,n,'inflection' if a.endswith('eth') or a in ('commest','beleevest') else 'compound' if '-' in a or ' ' in a or ' ' in b else 'possessive' if '’' in b else '-',samples[a,b]) for (a,b),n in counts.most_common()])
print(len(changes),len(counts))
for k,rows in blocks.items():
 expected=' '.join(t for s,t in rows)
 actual=' '.join(' '.join(E.fromstring(content[k+'.xhtml']).find('{*}body').itertext()).split())
 if expected!=actual:
  idx=next((i for i,(a,b) in enumerate(zip(expected,actual)) if a!=b),0);print(k,expected[idx-20:idx+65],actual[idx-20:idx+65])
  assert False


