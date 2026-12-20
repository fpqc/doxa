import csv,re,json,hashlib,sys,unicodedata as ud
from pathlib import Path
from collections import Counter
out=Path('..')
def rows(name):
 with (out/name).open(encoding='utf8') as f:return list(csv.reader(f,delimiter='\t'))[1:]
def write(name,head,seq):
 with (out/name).open('w',encoding='utf8',newline='') as f:
  w=csv.writer(f,delimiter='\t',lineterminator='\n');w.writerow(head.split());w.writerows(seq)
def flat(s):return re.sub(r'\W','',ud.normalize('NFKC',s.casefold()).replace('&','and').replace('æ','ae').replace('œ','oe'))
def data():
 for f in ['ox.epub','mo.epub','ox.pdf','mo.pdf','si.pdf','si.txt','../../Gutenberg-3207-original.epub','../../revision-5-reviewed/Leviathan-r5.epub','../Leviathan-r6-reviewed.epub']:
  yield f,hashlib.sha256(Path(f).read_bytes()).hexdigest()
write('fingerprints.tsv','file sha256',data())
r=rows('collation.tsv');log=rows('emendations.tsv')
picked={x[0] for x in log}
for x in log:picked.update(re.findall(r'\b(?:Molesworth|Oxford|collation) (\d+)',x[9]))
picked.update('7859 7860 12094 1554 1558 5726'.split())
index=[];openrows=[]
for row in r:
 i,k,section,block,w,cat,a,b,c,d,left,right=row
 if i in picked:label='R6A intervention'
 elif k=='head':label='title or heading alignment'
 elif k=='marg':label='marginal apparatus'
 elif i=='1908':label='foldout checked separately'
 elif cat=='parallel':label='parallel historical and modern forms'
 elif cat=='agree':label='R5 matches Oxford'
 elif re.search('[α-ωΑ-Ω]',c+d):label='Greek or transliteration'
 elif cat=='mo':label='Oxford supports Gutenberg'
 elif cat=='ox':label='Molesworth supports R5'
 elif re.search(r'\d',b+c+d):label='reference or numeral'
 elif re.search(r'^(judgement|baptis|authoris|connection|appearance|show|etc|prophes|acknowledgement|canonis|evangelis|scandalis|dependence|imposter)',b,re.I):label='spelling candidate'
 else:label='unresolved variant or boundary'
 index.append([i,label,flat(a),flat(b),flat(c),flat(d)])
 if label in ['Greek or transliteration','reference or numeral','unresolved variant or boundary','Molesworth supports R5','Oxford supports Gutenberg']:
  openrows.append([i,label,section,block,b,c,d,left,right])
write('classification.tsv','ID screen Gutenberg_key R5_key Oxford_key Molesworth_key',index)
write('residual-screen.tsv','ID screen section block R5 Oxford Molesworth left right',openrows)
print(Counter(x[1] for x in index))
print('issues',len(openrows))
print(Counter(x[4] for x in rows('modernization.tsv') if x[6]=='contextual'))
print([x[:4] for x in rows('collation.tsv') if len(x[7])>500])
print('images',[x[0] for x in log if 'image' in x[9]][:20])
print('mismatch',[(v[0],v[5]) for v in r if v[0] in picked and v[5] not in ['both','mixed']])
print(len(r),len(set((x[0],x[1]) for x in rows('revision-diff.tsv'))))

