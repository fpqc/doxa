from build import *
from itertools import chain
def norm(s):return ' '.join(s.split())
src=norm(' '.join(txt(x) for i,d in enumerate(docs[1:51],1) if i!=2 for x in d.iter() if x.tag in ['p','h2','h3','pre']))
orig=norm(' '.join(s for k in blocks if k!='title' for s,t in blocks[k]))
assert src==orig
result=' '.join(t for k in blocks if k!='title' for s,t in blocks[k])
for w in ['doeth','heareth','doth','hath','saith','thinketh','wil','shal','common-wealth']:
 def count(s):return len(re.findall(r'\b'+w+r'\b',s,re.I))
 print(w,count(orig),count(result))
 if w not in ['wil','shal','common-wealth']:assert count(orig)+ (counts['sayth','saith'] if w=='saith' else 0)==count(result)
 else:assert not count(result)
print('Total words',len(pattern.findall(src)))
for mode in (0,1):
 html='''<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>Leviathan · Spelling review</title>
<style>
*{box-sizing:border-box}body{background:#f7f4eb;color:#182c36;margin:0;font:18px/1.56 Georgia,serif}header{position:sticky;top:0;background:#132d3b;color:#fcf7eb;padding:14px 4%;font:15px system-ui;z-index:2}nav{display:flex;gap:1em;align-items:center;flex-wrap:wrap}b{letter-spacing:.14em}select{max-width:48vw;padding:6px;background:#fcf7eb;color:#132d3b;border:none;font:inherit}main{max-width:1280px;margin:auto;padding:1.2em 4%}article,.columns{display:grid;grid-template-columns:1fr 1fr;gap:4%;padding:.85em 0;border-top:1px solid #b6b7ae}article{position:relative}article:before{content:attr(data-n);position:absolute;left:-3.1em;top:1.7em;font:11px system-ui;color:#596974}p{margin:0;overflow-wrap:anywhere}del,ins{text-decoration:none;border-radius:2px}del{background:#f4d9c9;color:#642b1c}ins{background:#cfe6d7;color:#06473a}.columns{font:600 14px system-ui;border:0;padding-bottom:0;color:#efd195}section:not(:first-child),body.filter .same{display:none}h1{font-size:1.35em;font-weight:normal}small{font:14px system-ui} @media(max-width:760px){body{font-size:15px}article:before{display:none}select{max-width:90vw}nav{gap:.5em}}
</style><header><nav><b>LEVIATHAN</b><select aria-label="Section" id="chapter">'''
 for k in blocks:html+=f'<option value="{k}">{esc(titles[k])}</option>'
 html+='''</select><label><input type="checkbox" id="only"> Changed blocks only</label></nav><div class="columns"><div>Gutenberg · 3207</div><div>Revision 2</div></div></header><main>'''
 for k,rows in blocks.items():
  html+=f'<section id="{k}"><h1>{esc(titles[k])}</h1><small>{k} · {len(rows)} blocks</small>'
  for n,(s,t) in enumerate(rows,1):
   a,b,c,d=marked[k,n]
   def plain(text):return unescape(re.sub('</?(?:ins|del)>','',text))
   assert plain(a)==s and plain(b)==plain(d)==t and plain(c)==first[k,n]
   left,right=(a,b) if mode==0 else (c,d)
   cl='same' if left==right else 'changed'
   html+=f'<article data-n="{n}" class="{cl}"><p>{left}</p><p>{right}</p></article>'
  html+='</section>'
 html+='''</main><script>
const chooser=document.querySelector("select");
function show(){for(const part of document.querySelectorAll("section"))part.style.display=part.id===chooser.value?"block":"none";window.scrollTo(0,0)}
chooser.onchange=()=>{location.hash=chooser.value;show()};
document.querySelector("input").onchange=e=>document.body.classList.toggle("filter",e.target.checked);
if([...chooser.options].some(o=>o.value===location.hash.slice(1)))chooser.value=location.hash.slice(1);show();
</script></html>'''
 
 if mode:
  html=html.replace('Gutenberg · 3207','First independent edition').replace('Spelling review','Revision review')
 assert html.count('<del>')==html.count('<ins>')==(len(delta) if mode else len(changes))
 (out/('revision-review.html' if mode else 'review.html')).write_text(html,encoding='utf8')
assert seen=={'roles':300,'gods':216,'christs':38} and not old
assert {a for a,n in collections.Counter(a for a,b in counts).items() if n>1}=={'soveraigns','captaines'}
assert not ({b for a,b in counts} & {a for a,b in counts})
byblock=collections.defaultdict(list)
for k,n,j,rule,a,b,start in ledger:byblock[k,n].append((a,b,start))
for k,rs in blocks.items():
 def body(x):return norm(' '.join(E.fromstring(x).find('{*}body').itertext()))
 assert body(baseline[k+'.xhtml'])==' '.join(first[k,n] for n in range(1,len(rs)+1)),k
 for n,(orig,text) in enumerate(rs,1):
  restored=text
  for a,b,start in reversed(byblock[k,n]):
   assert restored[start:start+len(b)]==b
   restored=restored[:start]+a+restored[start+len(b):]
  assert restored==orig
  assert re.findall('[0-9]+',orig)==re.findall('[0-9]+',text)
  assert re.sub('[A-Za-z ’-]','',orig)==re.sub('[A-Za-z ’-]','',text)
  assert text.count('’')>=orig.count('’')
  for m in re.finditer(r'\b[A-Za-z]+’[dDtT]\b',orig):assert m[0] in text
for a,b in [('Gods of the Heathen','God’s people'),('False Christs','Christ’s'),('FREE-MAN','White-nesse'),('no Body Politic','nobody'),('In-powred Vertue','In-blown Vertue'),('Moses his','Moses’ seat'),('Magni-tude','Quali-ty'),('Re-Conning','re-cons'),('Commonwealth','COMMONWEALTH'),('men’s','man’s'),('falls not under','Falsehood')]:
 assert a in result and b in result,(a,b)
write('revision-diff.tsv','section block word gutenberg first_edition revision_2 rule source_context',delta)
write('protected.tsv','section block word spelling rule source_context',protected)
write('replay.tsv','section block word rule gutenberg revision_2 zero_based_revised_offset',ledger)
with (out/'spellings.csv').open('w',encoding='utf-8-sig',newline='') as file:
 with (out/'spellings.tsv').open(encoding='utf8') as srcfile:
  csv.writer(file,quoting=csv.QUOTE_ALL).writerows(csv.reader(srcfile,delimiter='\t'))
with ZipFile(book) as z:
 assert z.testzip() is None
 def ids(f):return {x.get('id') for x in E.fromstring(z.read(f)).iter() if x.get('id')}
 targets={f:ids(f) for f in z.namelist() if f.endswith('.xhtml')}
 links=[x.get('href') for x in E.fromstring(z.read('contents.xhtml')).findall('.//{*}a')]
 assert len(links)>700 and all('ch%02d.xhtml'%j in links for j in range(1,48))
 for url in links:
  f,sep,anchor=url.partition('#');assert f in targets and (not sep or anchor in targets[f])
 assert len([f for f in targets if f.startswith('ch')])==47
print('Changes',len(changes),'pairs',len(counts),'revision only',len(delta),'blocks',len(first),'links',len(links),'withheld',len(protected))
print(collections.Counter(row[6] for row in delta))
print(collections.Counter((a,b) for k,n,i,a,v,b,rule,ctx in delta if rule.startswith(('C','E','A05','A10'))))
print('New',sum(a==v for k,n,i,a,v,b,rule,ctx in delta),'Restored',sum(a==b for k,n,i,a,v,b,rule,ctx in delta))


assert sha256(book.read_bytes()).hexdigest()=='6f2bbe15ae3267e4e88291e08d99ace49a383dac951a070279d628ae129d55c0'
print('Rebuilt EPUB matches the checked file.')

