from edit import *
# Generate the auxiliary inventory from lower-case forms outside markup-protected quotations.
pool=defaultdict(list)
for loc,x in nodes.items():
 if loc in blocked or loc[0]=='ch38' and 35<=loc[1]<=39:continue
 s=re.sub('“[^”]*”',' ',new[loc])
 for y in x.findall('.//{*}span'):s=re.sub(r'\b'+re.escape(y.text)+r'\b',' ',s)
 for m in re.finditer(r'\b[a-z]+(?:’[a-z]+)?\b',s):
  pool[m[0]].append((*loc,s[max(0,m.start()-35):m.end()+35]))
cache=src/'dictionary-hits.txt'
if not cache.exists():
 dictionary=set((tmp/'words').read_text(encoding='utf8').lower().splitlines())
 cache.write_text('\n'.join(sorted(set(pool)&dictionary)),encoding='utf8')
known=set(cache.read_text('utf8').splitlines())
latin=set('aeternum aitia aletheian amartema ambarvalia animae antipapa aphorme aposunagogon aruspicina caprina cassii cerno civili coelum commodi concessi condigni condigno congrui congruo considium consilium consulti creando creatur crimen crimina dadochoi deorum diatribae dicit divina douloi edokamen egklema energumeni exoteron externo facere fatui ferculum finem huic iconium infundendo infunditur injungo instante interno jubeo jucunda jucundum juvando kakodaimen kleronomia kuriake kyrke laesae latreia legitima maior mediato meritum molesta molestum nosce ostenta paraitou paredokamen parlamentum peccatum periistaso philosophia pisteno poiein portenta prosopolepsia providentia prudentia prudentum racha ratiocinatio reminiscentia sacerdotale sapientia servare servire solertia spiritati sugkechumene summo summum teipsum thensa thensam theologia theou thereum upakouei ventriloqui versura versutia vocabulum volitio voluntate zelotarum zogria'.split())
def rate(w):
 if w in latin:return 'Foreign expression'
 if w in ('depession','exorted','entended','herealt','mamometan'):return 'Suspected defect'
 if w in ('oftner','wandring','threatning','ministery','hearkning','weakning','vertue','nesse'):return 'Protected spelling'
 if w in ('compleasance','depeculation','democraty','phrenesy','romants','aristotelity','leiturgy','sacramentation'):return 'Historical lexical item'
 if w in known:return 'Dictionary match'
 if w.endswith(('eth','est')):return 'Possible historical inflection'
 if re.fullmatch('[ivxlcdm]+',w):return 'Roman numeral'
 return 'Unresolved'
rows=[(w,len(ls),rate(w),*ls[0]) for w,ls in sorted(pool.items()) if len(ls)<3]
write('rare-words.tsv','form count assessment section block first_context',rows)
print(Counter(row[2] for row in rows))

