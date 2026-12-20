from corpus import *
from bs4 import BeautifulSoup
for name,last in [('ox','062'),('mo','803')]:
 z=ZipFile(name+'.epub');s=z.read(next(i for i in z.namelist() if i.startswith('Hobbes_'))).decode()
 d=BeautifulSoup(s,'html.parser')
 parts=[d.select_one('.type-dedication'),d.select_one('.type-introduction'),*d.select('div.type-chapter'),d.find(id=re.compile('_div_'+last+'$'))]
 print(len(parts),parts[-1].text[:105],parts[-1].text[-120:])
 def plain(x):return norm(x.get_text())
 h=[];body=[];marg=[];pages=[]
 for p in parts:
  for x in p.select('span.pb'):
   pages.append(x.text);x.decompose()
  for x in p.select('span.type-margin'):
   marg.append(plain(x));x.decompose()
  for x in p.select('h1,h2,h3,h4'):
   h.append(plain(x));x.decompose()
  body.append(plain(p))
 print(body[0][-180:],h[:4],marg[:8]);print([len(x) for x in body])
 if name=='ox':
  (src/'errata.txt').write_text(plain(d.find(id='lf0161_div_009')),encoding='utf8')
  h.extend(plain(x) for x in d.select('.type-part > h2,.original_titlepage'))
 for key,items in [('body',body),('marg',marg),('head',h),('pages',pages)]:
  (src/(name+key+'.txt')).write_text('\n'.join(items),encoding='utf8')
print(Counter((tag(x),x.get('class')) for x in nodes.values()))
print([(l,s[:45]) for l,s in list(blocks.items())[:23]])
