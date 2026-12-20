from edit7 import *
import html
book=out/'Leviathan-r7.epub'
def page(title,body,kind='backmatter',cls=''):
 return f'<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="en-GB" lang="en-GB"><head><title>{title}</title><link rel="stylesheet" href="book.css" type="text/css"/></head><body epub:type="{kind}" class="{cls}">{body}</body></html>'
dedication='To the extent possible under law, the contributors dedicate their rights in the textual reconstruction, editorial decisions and notes of this edition to the public domain under CC0 1.0 Universal. This dedication does not cover Doxa branding, illustrations, source reproductions or the embedded font.'
new['notes.xhtml']=new['notes.xhtml'].replace('<h2>Illustrations and type','<h2>Public domain dedication</h2><p>'+dedication+' <a href="https://creativecommons.org/publicdomain/zero/1.0/">CC0 1.0 Universal</a></p><h2>Illustrations and type')
new['licence.xhtml']=page('Font licence','<section><h1>Font licence</h1>'+''.join('<p>'+html.escape(p)+'</p>' for p in re.split(r'\n\s*\n',(src/'OFL.txt').read_text('utf8').strip()))+'</section>',cls='licence')
github='https://github.com/fpqc/doxa'
new['end.xhtml']=page('Doxa',f'<section epub:type="colophon"><figure><a href="{github}"><img src="doxa-tan.png" alt="Doxa-tan asleep beside a stack of books. Visit Doxa on GitHub."/></a></figure><h1><a href="{github}" aria-label="Doxa on GitHub"><img src="doxa.svg" alt=""/>Doxa</a></h1><p>Leviathan</p><p>Restored, modernised, and dedicated to the public domain by the Doxa team.</p><p><a href="{github}">github.com/fpqc/doxa</a></p><p>Doxa reading edition · CC0 1.0</p></section>',cls='end')
new['book.css']+='\n'+(src/'style.css').read_text('utf8')+'''
.end { text-align:center; }
.end figure { margin: 16% auto 1.8em; }
.end figure img { max-width: 85%; width: 199px; border-radius: .45em; }
.end h1 { margin: .55em auto 1em; font: normal 2em Georgia,serif; letter-spacing:.01em; }
.end h1 a, .end figure a { text-decoration: none; color: inherit; }
.end p a { color: inherit; text-underline-offset: .2em; }
.end p + p { max-width: 19em; margin: .65em auto; text-wrap: balance; }
.end p:last-child { margin-top: 2.25em; font-size: .82em; }
.end h1 img { height: 1.05em; vertical-align: -.15em; margin-right: .23em; }
.end p { font-size:.92em; text-indent:0; line-height:1.65; }
.end p:first-of-type { font: 600 1.42em "Cormorant SC",serif; letter-spacing:.08em; margin-bottom:.38em; }
'''
for name,title,pic,alt in [('jacket','Cover','cover.png','Leviathan by Thomas Hobbes. A crowned sovereign made of citizens holds a sword and a crozier above a town.'),('frontispiece','Frontispiece','frontispiece.png','Engraved title page of Leviathan, London, 1651. The sovereign rises above the town. Paired emblems of temporal and ecclesiastical power flank the title.')]:
 new[name+'.xhtml']=page(title,f'<figure><img src="{pic}" alt="{alt}"/></figure>','cover' if name=='jacket' else 'frontmatter','plate')
new['contents.xhtml']=new['contents.xhtml'].replace('<ol><li><a href="dedication.xhtml">','<ol><li><a href="frontispiece.xhtml">Frontispiece</a></li><li><a href="dedication.xhtml">').replace('</ol></nav>','<li><a href="end.xhtml">Colophon</a></li></ol></nav>',1)
del new['cover.svg']
new['cover.png']=(src/'cover-preview.png').read_bytes()
new['frontispiece.png']=(src/'British-Museum-1651.png').read_bytes()
new['doxa.svg']=(src.parents[2]/'branding/app-icon/source/doxa.svg').read_bytes()
for f in ['CormorantSC-SemiBold.ttf','doxa-tan.png']:new[f]=(src/f).read_bytes()
op=new['book.opf'].replace('9ddfea2c-d174-44b3-848e-2bd5cf355559','5b8ae4bc-8639-4067-8396-eb83d7813641').replace('Sixth reading edition (R6, second review).','Doxa reading edition (revision 7). Modernised spelling.').replace('</metadata>','<dc:rights>'+dedication+'</dc:rights></metadata>').replace('href="cover.svg" media-type="image/svg+xml"','href="cover.png" media-type="image/png"')
for n,f,mime in [(n,n+'.xhtml','application/xhtml+xml') for n in ['jacket','frontispiece','licence','end']]+[('print','frontispiece.png','image/png'),('logo','doxa.svg','image/svg+xml'),('girl','doxa-tan.png','image/png'),('smallcaps','CormorantSC-SemiBold.ttf','font/ttf')]:
 op=op.replace('</manifest>',f'<item id="{n}" href="{f}" media-type="{mime}"/></manifest>')
new['book.opf']=op.replace('<spine>','<spine><itemref idref="jacket"/><itemref idref="frontispiece"/>').replace('</spine>','<itemref idref="licence" linear="no"/><itemref idref="end"/></spine>')
with ZipFile(book,'w') as z:
 for f,s in new.items():
  z.writestr(ZipInfo(f,(2026,12,20,0,0,0)),s,ZIP_STORED if f=='mimetype' else ZIP_DEFLATED)
with ZipFile(book) as z:z.extractall(tmp/'proof')
print(sha(book))

