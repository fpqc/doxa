from pathlib import Path
f=Path('edit.py')
s=f.read_text('utf8')
s='\n'.join(line for line in s.splitlines() if not line.startswith(('ledger(\'modernization','print(','for l,a in breaks')))
s+=r"""
for l,s in list(B.items()):
 for a,b,why in [('town an university','town, an university','enumeration'),('a king an eternal king','a king, an eternal king','apposition'),('14:62. and more','14:62, and more','continue the argument'),('said before, (chap. 8),','said before (chap. 8),','parenthetical reference'),('Ezekiel 14.14, and James 5.11','Ezekiel 14:14, and James 5:11','paired references'),('bruit beasts','brute beasts','adjective before beasts'),('ammianus Marcellinus','Ammianus Marcellinus','historian'),('juventius the','Juventius the','personal name'),('is this that he that worshippeth','is this, that he that worshippeth','introduce conclusion'),('the government of a town, an university','the government of a town, an university','list')]:
  if a!=b and a in s:local(l,a,b,why,'context of restoration',stage='B',cause='editorial',kind='style')
for l in [('ch15',64),('ch22',26),('ch32',4),('ch17',14)]:
 s=B[l];local(l,s,s[0].lower()+s[1:],'Continue the marginal summary','Oxford margins',stage='B',cause='editorial',kind='boundary')
 if l in breaks:breaks[l]=breaks[l].lower()
for k in ['ch16','ch27']:
 s=B[k,3];local((k,3),s,s.replace(' what',', what'),'Match definition summaries','house style',stage='B',cause='editorial',kind='style')
ledger('modernization.tsv',sty)
"""
f.write_text(s,'utf8')
f=Path('build.py');s=f.read_text('utf8').replace("('ch43',40),","('ch15',63),('ch22',25),('ch17',13),('ch32',3),('ch43',40),").replace("('ch43',41),","('ch15',64),('ch22',26),('ch43',41),")
s=s.replace("('ch24',3):B['ch24',3]","**{(k,n):B[k,n] for k,n in [('ch16',3),('ch24',3),('ch27',3),('ch29',3),('ch32',3),('ch30',18),('ch46',9)]}").replace("if k=='ch24':","if n==3:").replace("par.remove(x);a=nodes[k,4];par.remove(a);y.text+=' ';a.tag=ns+'span';y.append(a)","""par.remove(x)
   if k in ('ch24','ch32'):
    a=nodes[k,4];par.remove(a);y.text+=' ';a.tag=ns+'span';y.append(a)""").replace("x.set('id','continuation'+str(n));assert x.text.startswith(h+' '),l;x.text=x.text[len(h)+1:]","""if l in breaks:
    x.set('id','continuation'+str(n));assert x.text.startswith(h+' '),l;x.text=x.text[len(h)+1:]""").replace("par.remove(a);wrap.append(a)\n for n,cut","""par.remove(a)
    if l in breaks or a!=x:wrap.append(a)
 root=et['ch17'];x=nodes['ch17',13];y=nodes['ch17',14];a=parent(root,x);b=parent(root,y)
 x.text+=' ';b.remove(y);y.tag=ns+'span';y.attrib.pop('class',None);x.append(y)
 for q in list(b):b.remove(q);a.append(q)
 parent(root,b).remove(b)
 anchor=next(q for q in nav.iter(ns+'a') if q.get('href')=='ch17.xhtml#'+b.get('id'))
 li=parent(nav,anchor);parent(nav,li).remove(li)
 ET.SubElement(x,ns+'span',{'id':b.get('id')})
 for n,cut""")
f.write_text(s,'utf8')
