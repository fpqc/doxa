from pathlib import Path
def replace(f,a,b):
 p=Path(f);s=p.read_text('utf8');assert a in s,a;p.write_text(s.replace(a,b),'utf8')
replace('corpus.py','build/leviathan6','build/leviathan6final')
replace('render.cjs','leviathan6/','leviathan6final/')
replace('build.py','from markup import *','from markup import *\nfrom review import *')
replace('build.py','def publish():',r'''def apparatus(root,k):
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
def publish():''')
replace('build.py',"  content[k+'.xhtml']=", "  apparatus(et[k],k)\n  content[k+'.xhtml']=")
replace('build.py',"   if h is not None:", "   if h is not None and sec.get('class')!='marginal':")
replace('build.py'," phrases=['χειροτονήσαντες", " phrases=sorted(set(greek.values()),key=len,reverse=True)+['χειροτονήσαντες")
replace('build.py',"if m[0].startswith(('π','χ'))","if m[0] in greek.values() or m[0].startswith(('π','χ'))")
replace('build.py','and references generally accompany the relevant passage.','and the linked notes headed “Marginal references” preserve citations checked in the margins of the 1651 Head printing. Follow a note number back to the passage. Other citations remain in the text. In Chapter XX the two references to Colossians follow the order printed in the margin.')
replace('build.py','Some Greek examples remain in transliteration.','Greek examples use expanded ligatures and editorial accents. Some readings remain in transliteration. In Chapter XV, “so long as a man” follows Molesworth where the first printing lacks “as” and the electronic source lacks “a”.')
replace('build.py','3d831cab-701f-408a-9649-32525050c953','9ddfea2c-d174-44b3-848e-2bd5cf355559')
replace('build.py','R6 Reviewed','R6, second review')
for f in ['build.py','audit.py']:replace(f,'Leviathan-r6-reviewed.epub','Leviathan-r6-final.epub')
replace('audit.py',"f[:-6] in root and (not part or part in ids(root[f[:-6]]))","(not f or f[:-6] in root) and (not part or part in ids(root[f[:-6] or k]))")
replace('audit.py',"(A,B,'modernization.tsv')","(A,R6,'modernization.tsv')")
replace('audit.py',"(orig,'word-diff')","(orig,'word-diff'),(R6,'final-pass')")
replace('audit.py','if old is blocks:',"if old is R6:\n  (out/'final-pass.txt').write_text('R6 Reviewed to R6 Final. Section, block, before and after offsets, old and new text, left and right context. See notes.tsv for moved references.\\n'+''.join(json.dumps(row,ensure_ascii=False)+'\\n' for row in rows),'utf8')\n if old is blocks:")
replace('audit.py','to R6 Reviewed.', 'to R6 Final. See notes.tsv for moved references.')
replace('audit.py',"if tag(x)=='q':","if tag(x)=='q':")
with open('book.css','a',encoding='utf8') as f:f.write("""
.noteref { font-size: .72em; vertical-align: super; line-height: 0; text-decoration: none; color: inherit; }
.marginal { margin-top: 2.5em; border-top: 1px solid; padding-top: .4em; font-size: .9em; }
.marginal aside { margin: .6em 0; }
.marginal a { color: inherit; margin-right: .4em; }
.marginal .editor { font-style: italic; }
span:lang(grc) { font-family: serif; }
""")
