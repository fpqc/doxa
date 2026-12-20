from pathlib import Path
f=Path('edit.py');s=f.read_text('utf8').replace("ledger('emendations.tsv',log)",'''local(('ch31',22),'no worship, because a sign','no worship, because no signs of honour; and no signs of honour, because a sign','Restore the two steps connecting worship to the recognition of a sign','SI PDF leaf 205 image, Oxford scan 311 and collation 7050',kind='omission')
local(('ch46',20),'disputed with Saint Steven','disputed (Acts 6:9) with Saint Steven','Restore the reference in the text','SI PDF leaf 383 image, Oxford and Molesworth 12897',kind='citation')
local(('ch42',7),'Chapt. 16','chap. 13','Print gives 13 though chapter 16 discusses persons','SI PDF leaf 282 image, Oxford and Molesworth 9359',kind='citation')
local(('ch42',90),'cheirotonesantes autoispresbuterous kat ekklesian','χειροτονήσαντες αὐτοῖς πρεσβυτέρους κατ’ ἐκκλησίαν','Separate the conjoined pronoun and noun, expand Greek ligatures with conventional accents','SI PDF leaf 304 image and collation 10117',kind='Greek')
local(('ch45',25),'by another, whether, as a slave, or a voluntary servant;','by another;','Remove first copy of the duplicated qualification','SI PDF leaf 372 image, Oxford and Molesworth 12537',kind='deletion')
ledger('emendations.tsv',log)''')
s+=r"""
for l,s in list(B.items()):
 for hit in reversed(list(re.finditer(r'\b(?:later|advise)\b',s))):
  if hit[0]=='advise':
   if l not in [('ch11',35),('ch19',8),('ch19',15),('ch25',11),('ch25',17),('ch25',20)]:continue
   v='advice';why='Noun denoting counsel, retain advise for the verb'
  else:
   if l in [('ch12',8),('ch12',33),('ch14',54),('ch14',55),('ch33',35),('ch44',30)] or s[hit.end():].startswith((' ages',' end of')):continue
   v='latter';why='Second of contrasted items, retain later for time'
  update('C'+str(len(sty)+1),l,*hit.span(),v,why,'Contextual modern word distinction',cause='historical orthography',kind='contextual',stage='B')
ledger('modernization.tsv',sty)
"""
f.write_text(s,'utf8')
f=Path('build.py');s=f.read_text('utf8').replace("phrases=['credo","phrases=['χειροτονήσαντες αὐτοῖς πρεσβυτέρους κατ’ ἐκκλησίαν','credo").replace("startswith('π')","startswith(('π','χ'))").replace('belong to Isaiah 66.','belong to Isaiah 66. In Chapter XLII, the printed reference to Chapter XIII stands, though the discussion of persons is in Chapter XVI.').replace(' for k in order:\n  for sec',""" x=nodes['ch09',6]
 y=next(z for z in x.iter(ns+'dfn') if z.text=='Engineers')
 a=parent(x,y);assert a.text.endswith('science of ');a.text=a.text[:-11];y.text='science of Engineers'
 for k in order:
  for sec""")
f.write_text(s,'utf8')
