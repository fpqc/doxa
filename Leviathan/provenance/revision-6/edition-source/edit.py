from corpus import *
p=json.load(open(src/'prepared.json'))
readings={int(i):s for i,s in (v.split(' ',1) for v in (src/'readings.txt').read_text('utf8').splitlines())}
seen=set(map(int,'3080 8666 8814 9276 9713 12220 10020 2700 2701 1557 908 5726 9159 8353 11281 6814 8369 10999 4018 13528 11321 934 3199 8524 4914 4915'.split()))
A=blocks.copy();log=[];B={};sty=[]
def update(i,l,m,e,v,why,source,confidence='high',cause='inherited',kind='reading',stage='A'):
 d=A if stage=='A' else B;s=d[l];before=s[m:e];assert before!=v,(i,v)
 d[l]=s[:m]+v+s[e:]
 (log if stage=='A' else sty).append([i,*l,m,before,v,kind,cause,why,source,confidence,'yes' if stage=='A' else 'rule',s[max(0,m-43):m]+'⟦'+before+'⟧'+s[e:e+43]])
def local(l,old,new,why,source,stage='A',cause='inherited',kind='reading'):
 s=(A if stage=='A' else B)[l];assert s.count(old)==1,(l,old)
 a=s.index(old);update('L'+str(len(log)+len(sty)+1),l,a,a+len(old),new,why,source,cause=cause,kind=kind,stage=stage)
for num,item in reversed(list(p.items())):
 i=int(num);l,m,e,b,c,pre,post,(page,score,_,_),mo,gut=item;l=tuple(l)
 if i in [5726,7859,7860,12094]:continue
 assert A[l][m:e]==b
 v=readings.get(i,c.lower())
 printed=i in seen or len(c.split())>=6
 srcnote=('SI PDF leaf '+str(page)+' image, ' if printed else '')+'Oxford '+num+(', Molesworth' if mo or not c else '')
 why='Concordant historical wording restores the clause in context'
 if printed:why='Head reading checked in print against immediate context'
 if i==908 or i==12164:why='Repeated endpoint caused a skip also present in Molesworth'
 if i==8814:why='Preserve printed reference despite apparent authorial miscitation'
 if i==6814:why='War delayed, as in Molesworth. The Head spells it differed with doubled f'
 if i==8369:why='Passive participle after be. Historical lead survives in Oxford, Molesworth confirms led'
 if i in [7858,12093]:why='Rejoin consecutive alignment fragments at the repeated sentence boundary'
 if i in [419,520,540]:why='Restore grammatical form in marginal summary'
 if i==10007:why='The contrast is between laws and advice, not assemblies'
 if i==10029:m-=4;assert A[l][m:e]=='any publicly';v='anything publicly'
 if i==3729:m-=1;v+=' (';assert A[l][m:e]=='('
 elif not b:v+=' '
 if not v:
  if A[l][e:e+1]==' ':e+=1
  else:m-=1
 if i==5034:m-=2;v=', (chap. 8), '
 if i==4018:m-=1;v='they '
 kind='citation' if i in [8814,9276,9713,12220,9449,5034] else 'omission' if not b or len(v.split())>=len(b.split())+3 else 'deletion' if not v else 'reading'
 update(i,l,m,e,v,why,srcnote,'probable' if i in [6814,8369] else 'high','project interpretation' if i==10007 else 'inherited',kind)
local(('ch42',173),'decreed, and the popes have decreed,','decreed,','Remove repeated clause','Oxford and Molesworth 10971')
for old,v in [('pisteno eis','πιστεύω εἰς'),('pisteno anto','πιστεύω αὐτῷ')]:
 local(('ch07',10),old,v,'Restore Greek script, expanding the printed stigma ligature','SI PDF leaf 43 image',kind='Greek')
for n,old,v in [(23,' secondly, by false',''),(24,'Teachers,','Secondly, by false teachers,')]:
 local(('ch27',n),old,v,'Move the enumeration out of the summary into its clause','SI PDF leaf '+str(p['5726'][7][0])+' image',kind='boundary')
def ledger(name,rows):write(name,'id section block offset before after category origin rationale evidence confidence contextual_review context',rows)
local(('ch31',22),'no worship, because a sign','no worship, because no signs of honour; and no signs of honour, because a sign','Restore the two steps connecting worship to the recognition of a sign','SI PDF leaf 205 image, Oxford scan 311 and collation 7050',kind='omission')
local(('ch46',20),'disputed with Saint Steven','disputed (Acts 6:9) with Saint Steven','Restore the reference in the text','SI PDF leaf 383 image, Oxford and Molesworth 12897',kind='citation')
local(('ch42',7),'Chapt. 16','chap. 13','Print gives 13 though chapter 16 discusses persons','SI PDF leaf 282 image, Oxford and Molesworth 9359',kind='citation')
local(('ch42',90),'cheirotonesantes autoispresbuterous kat ekklesian','χειροτονήσαντες αὐτοῖς πρεσβυτέρους κατ’ ἐκκλησίαν','Separate the conjoined pronoun and noun, expand Greek ligatures with conventional accents','SI PDF leaf 304 image and collation 10117',kind='Greek')
local(('ch45',25),'by another, whether, as a slave, or a voluntary servant;','by another;','Remove first copy of the duplicated qualification','SI PDF leaf 372 image, Oxford and Molesworth 12537',kind='deletion')
ledger('emendations.tsv',log)
B=A.copy()
breaks={}
for line in """11 33 kindness
11 40 wrong
11 41 peace
12 11 come
12 34 heathen
12 36 same
14 34 future
15 64 security
22 26 never
31 9 prophetic
31 10 omnipotence
36 23 Scripture.
36 25 spirit.
42 70 sovereigns
42 159 bishops
43 21 faith,
43 41 Christian,
44 34 resurrection""".splitlines():
 k,n,end=line.split();l='ch'+k,int(n);s=B[l];a=s.index(end+' ')+len(end)
 lead=s[:a].rstrip(',');tail=s[a+1:]
 if l==('ch43',41):lead='whether Christian'
 if l==('ch44',34):lead=lead[0].lower()+lead[1:]
 v=lead+' '+tail[0].upper()+tail[1:]
 if v!=s:local(l,s[:a+2],v[:len(lead)+2],'Separate summary from prose','Oxford marginalia',stage='B',kind='boundary')
 breaks[l]=lead
for l,s in list(B.items()):
 for regex,v,reason in [(r'\bS\. (?=(?:Paul|Peter|John|Mark|Joh|Matthew|Luke|Thomas|Barnabas|Steven|Matth|Cyprian|Mat|Bernard)\b)','St. ','saint abbreviation'),(r'\bacquital\b','acquittal','doubled consonant'),(r'\binfereth\b','inferreth','doubled consonant before historical ending'),(r'\binrowleth\b','enrolleth','verb enrol with historical ending'),(r'\bimposters\b','impostors','agent noun'),(r'\bimposter\b','impostor','agent noun'),(r'chap\. 65\.20','chap. 65:20','chapter and verse'),(r'Mar\. 10\. 38\. & Luke 12:50','Mark 10:38 & Luke 12:50','paired references'),(r'natures preservation','nature’s preservation','possessive'),(r'of civil honour; the fountain','of civil honour, the fountain','reconnect subject'),(r'he that having sufficient security that others shall observe the same laws towards him,','he that, having sufficient security that others shall observe the same laws towards him,','bound the qualification'),(r'again, he that, having','again, he that, having','bound the qualification')]:
  for hit in reversed(list(re.finditer(regex,B[l]))):
   if hit[0]!=v:update('B'+str(len(sty)+1),l,*hit.span(),v,reason,'R6 house style',cause='editorial',kind='style',stage='B')

local(('ch02',next(n for (k,n),s in B.items() if k=='ch02' and 'now adays' in s)),'now adays','nowadays','Close ordinary compound','house style',stage='B',cause='editorial',kind='style')
local(('ch24',4),'Of sea and land','of sea and land','Continuation of one marginal heading','Oxford margin',stage='B',cause='editorial',kind='boundary')
local(('ch43',40),B['ch43',40],B['ch43',40]+',','Attach Christian qualification to heading','Oxford margin',stage='B',cause='editorial',kind='boundary')
for l,s in list(B.items()):
 for a,b,why in [('town an university','town, an university','enumeration'),('a king an eternal king','a king, an eternal king','apposition'),('14:62. and more','14:62, and more','continue the argument'),('said before, (chap. 8),','said before (chap. 8),','parenthetical reference'),('Ezekiel 14.14, and James 5.11','Ezekiel 14:14, and James 5:11','paired references'),('bruit beasts','brute beasts','adjective before beasts'),('ammianus Marcellinus','Ammianus Marcellinus','historian'),('juventius the','Juventius the','personal name'),('is this that he that worshippeth','is this, that he that worshippeth','introduce conclusion'),('the government of a town, an university','the government of a town, an university','list')]:
  if a!=b and a in s:local(l,a,b,why,'context of restoration',stage='B',cause='editorial',kind='style')
for l in [('ch15',64),('ch22',26),('ch32',4),('ch17',14)]:
 s=B[l];local(l,s,s[0].lower()+s[1:],'Continue the marginal summary','Oxford margins',stage='B',cause='editorial',kind='boundary')
 if l in breaks:breaks[l]=breaks[l].lower()
for k in ['ch16','ch27']:
 s=B[k,3];local((k,3),s,s.replace(' what',', what'),'Match definition summaries','house style',stage='B',cause='editorial',kind='style')
ledger('modernization.tsv',sty)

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
