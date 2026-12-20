from source import *
from bs4 import BeautifulSoup
fin=prev.parent
def read(f):return list(csv.DictReader((fin/(f+'.tsv')).open(encoding='utf8'),delimiter='\t'))
if __name__=='__main__':
 for n in ['mo','ox']:
  z=ZipFile(wit/(n+'.epub'));s=z.read(next(i for i in z.namelist() if i.startswith('Hobbes_'))).decode()
  d=BeautifulSoup(s,'html.parser')
  pages=collections.defaultdict(list);page='?'
  for x in d.select('span.pb'):x.replace_with(' '+x.text+' ')
  for t in d.stripped_strings:
   m=re.search(r'Page: \[(.*?)\]',t)
   if m:page=m[1];continue
   pages[page].append(t)
  pages={p:' '.join(a) for p,a in pages.items()}
  print(n,len(pages),list(pages)[:18],pages.get('25','')[:110])
  (src/(n+'pages.json')).write_text(json.dumps(pages),'utf8')
  body=(wit/(n+'body.txt')).read_text('utf8')
  print(re.findall(r'.{24}Damasus.{40}',body))
  if n=='mo':
   c=collections.Counter(re.findall(r"\b[A-Za-z]{3,}\b",body))
   b=collections.Counter(re.findall(r"\b[A-Za-z]{3,}\b",' '.join(B.values())))
   print('gaz',*sorted(w for w in b if w.islower() and c[w.title()] and c[w.title()]>=c[w]*2 and b[w]<20))
 for f in ['emendations','modernization']:
  r=read(f);print(f,collections.Counter(x['category'] for x in r));print([x['evidence'] for x in r if 'image' in x['evidence']][:8]);print([x['evidence'] for x in r[::19]])
 print([(k,v) for k,v in B.items() if k[0]=='ch38' and k[1]=='b40'][0][1][-580:])


