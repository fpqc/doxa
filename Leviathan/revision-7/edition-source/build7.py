from edit7 import *
import html
book=out/'Leviathan-r7.epub'
def page(title,body,kind='backmatter',cls=''):
 return f'<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="en-GB" lang="en-GB"><head><title>{title}</title><link rel="stylesheet" href="book.css" type="text/css"/></head><body epub:type="{kind}" class="{cls}">{body}</body></html>'
dedication='To the extent possible under law, the Doxa team dedicates all copyright and related rights it owns in this edition to the public domain under CC0 1.0 Universal. This includes the reconstruction, notes, design, illustrations and Doxa branding. Third-party rights are unaffected. Cormorant SC is distributed under the SIL Open Font License 1.1.'
new['notes.xhtml']=new['notes.xhtml'].replace('<h2>Illustrations and type','<h2>Public domain dedication</h2><p>'+dedication+' <a href="https://creativecommons.org/publicdomain/zero/1.0/">CC0 1.0 Universal</a></p><h2>Illustrations and type')
new['licence.xhtml']=page('Font licence','<section><h1>Font licence</h1>'+''.join('<p>'+html.escape(p)+'</p>' for p in re.split(r'\n\s*\n',(src/'OFL.txt').read_text('utf8').strip()))+'</section>',cls='licence')
github='https://github.com/fpqc/doxa'
new['end.xhtml']=page('Doxa',f'<section class="colophon" epub:type="colophon"><figure><a href="{github}"><img class="sleeping" src="doxa-tan.png" width="300" height="164" alt="Doxa-tan asleep beside a stack of books. Visit Doxa on GitHub."/></a></figure><h1><a href="{github}" aria-label="Doxa on GitHub"><img class="mark" width="32" height="30" src="doxa.png" alt=""/>Doxa</a></h1><p>Restored, modernised, and dedicated to the public domain by the Doxa team. <a class="address" href="{github}">github.com/fpqc/doxa</a></p></section>',cls='end')
new['flyleaf.xhtml']=page('Flyleaf','<figure class="flyleaf"><img width="280" height="140" src="reading.png" alt="Doxa-tan reading beside a stack of books."/></figure>','frontmatter','opening')
new['book.css']+='\n'+(src/'style.css').read_text('utf8')+'\n'+(src/'ornaments.css').read_text('utf8')
# The reader may substitute a font without smcp. Preserve mixed-case source text.
def caps(match):
 parts=re.split(r'(<[^>]*>|&[^; ]+;)',match[0])
 return ''.join(x if i%2 else re.sub(r'[A-Z]+',r'<span class="capital">\g<0></span>',x) for i,x in enumerate(parts))
for f in list(new):
 if f.endswith('.xhtml'):
  new[f]=re.sub(r'<h2 [^>]*class="summary"[^>]*>.*?</h2>',caps,new[f],flags=re.S)
for name,title,pic,alt in [('jacket','Cover','cover.png','Leviathan by Thomas Hobbes. A crowned sovereign made of citizens holds a sword and a crozier above a town.'),('frontispiece','Frontispiece','frontispiece.png','Engraved title page of Leviathan, London, 1651. The sovereign rises above the town. Paired emblems of temporal and ecclesiastical power flank the title.')]:
 new[name+'.xhtml']=page(title,f'<figure><img src="{pic}" alt="{alt}"/></figure>','cover' if name=='jacket' else 'frontmatter','plate')
new['contents.xhtml']=new['contents.xhtml'].replace('<ol><li><a href="dedication.xhtml">','<ol><li><a href="frontispiece.xhtml">Frontispiece</a></li><li><a href="dedication.xhtml">').replace('</ol></nav>','<li><a href="end.xhtml">Colophon</a></li></ol></nav>',1)
del new['cover.svg']
new['cover.png']=(src/'cover-preview.png').read_bytes()
new['frontispiece.png']=(src/'British-Museum-1651.png').read_bytes()
new['doxa.png']=(src/'doxa.png').read_bytes()
for f in ['CormorantSC-SemiBold.ttf','doxa-tan.png','reading.png']:new[f]=(src/f).read_bytes()
op=new['book.opf'].replace('9ddfea2c-d174-44b3-848e-2bd5cf355559','44bcb912-2839-4dad-93e4-067592d289f5').replace('Sixth reading edition (R6, second review).','Doxa reading edition (revision 7). Modernised spelling.').replace('</metadata>','<dc:rights>'+dedication+'</dc:rights></metadata>').replace('href="cover.svg" media-type="image/svg+xml"','href="cover.png" media-type="image/png"')
for n,f,mime in [(n,n+'.xhtml','application/xhtml+xml') for n in ['jacket','flyleaf','frontispiece','licence','end']]+[('print','frontispiece.png','image/png'),('logo','doxa.png','image/png'),('girl','doxa-tan.png','image/png'),('awake','reading.png','image/png'),('smallcaps','CormorantSC-SemiBold.ttf','font/ttf')]:
 op=op.replace('</manifest>',f'<item id="{n}" href="{f}" media-type="{mime}"/></manifest>')
new['book.opf']=op.replace('<spine>','<spine><itemref idref="jacket"/><itemref idref="flyleaf"/><itemref idref="frontispiece" properties="page-spread-left"/>').replace('</spine>','<itemref idref="licence" linear="no"/><itemref idref="end"/></spine>')
new['book.opf']=new['book.opf'].replace('<itemref idref="title"/>','<itemref idref="title" properties="page-spread-right"/>')
with ZipFile(book,'w') as z:
 for f,s in new.items():
  z.writestr(ZipInfo(f,(2026,12,20,0,0,0)),s,ZIP_STORED if f=='mimetype' else ZIP_DEFLATED)
with ZipFile(book) as z:z.extractall(tmp/'proof')
print(sha(book))
