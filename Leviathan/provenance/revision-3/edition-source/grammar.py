from cases import *
# All of the following readings refer to the pinned R2 text. Locations are R2 block numbers.
quotes={
('ch34',34):('22.30.) In the resurrection','22.30.) “In the resurrection','The citation and surviving closing mark bound the quotation.'),
('ch35',16):('one Jesus. The Kingdom therefore','one Jesus.” The Kingdom therefore','The inference beginning with The Kingdom therefore returns to the author.'),
('ch36',7):('that was made; And (Heb.', 'that was made;” And (Heb.', 'The next independently introduced citation begins here.'),
('ch36',14):('head uncovered: For Prophecy','head uncovered:” For Prophecy','The gloss on the quoted use of prophecy begins here.'),
('ch38',40):('is of the Jews (Ex Judais','is of the Jews” (Ex Judais','The Latin gloss and following paraphrase explicitly explain the quoted words.'),
('ch42',101):('of their substance.', 'of their substance.”','End of the passage introduced as the words of Luke.'),
('ch42',103):('live of the Gospel. From which','live of the Gospel.” From which','From which begins the inference from the passage.'),
('ch42',119):('8.17.)” and laid','8.17.) “and laid','The mark after the citation faces the wrong direction. A closing mark follows Ghost.'),
('ch42',128):('Church on thee; and yet','Church on thee;” and yet','The hypothetical speech ends before the assessment of the allusion.'),
('ch42',140):('justice and judgement.', 'justice and judgement.”','The cited speech ends with the paragraph.'),
('ch42',167):('God’s ordinance: But it is certain','God’s ordinance:” But it is certain','But introduces the author’s rejoinder to the quoted objection.'),
('ch42',174):('order to the Spiritual. As for','order to the Spiritual.” As for','As for introduces the analysis of the cited premise.'),
('ch44',57):('3. 13.) The Fire shall','3. 13.) “The Fire shall','The reference introduces a sentence with a surviving closing mark.'),
('ch44',61):('to the Lord. “The seventh','to the Lord.” The seventh','The seventh continues the numbered argument after the quoted proverb.')}
typos={'Goverment':'Government','Govenors':'Governors','contaned':'contained','comformable':'conformable','Transsubstantiation':'Transubstantiation','posession':'possession'}
proofs={'Goverment':'Repeated government of constructions elsewhere and the missing nasal before the suffix.','Govenors':'Parallel occurrences of governors in the same account of offices and authority.','contaned':'The surrounding passive construction is repeated as contained in the name elsewhere.','comformable':'The form conformable occurs elsewhere in the same function. The following hereunto confirms the construction.','Transsubstantiation':'The same technical term recurs with one s at the morphological boundary.','posession':'The same noun recurs as possession. The single s is isolated.'}
brit={}
for pair in """honor honour honorable honourable honoring honouring honored honoured honors honours favorable favourable favorite favourite favorites favourites neighbor neighbour color colour colored coloured clamor clamour armor armour center centre theaters theatres judgment judgement judgments judgements acknowledgment acknowledgement fulfill fulfil authorize authorise authorized authorised authorizing authorising authorizeth authoriseth baptize baptise baptized baptised baptizing baptising civilized civilised scandalizeth scandaliseth connexion connection connexions connections""".splitlines():
 u=pair.split();brit.update(zip(u[::2],u[1::2]))
modern=dict(sels='sells',cals='calls',fel='fell',al='all',naturall='natural',dependance='dependence',dependant='dependent',apparence='appearance',apparant='apparent',wherof='whereof',chappel='chapel',chappels='chapels',charets='chariots',smoak='smoke',scabbs='scabs',stroak='stroke',stroaks='strokes',sindged='singed',moneths='months',suspition='suspicion',iland='island',ilands='islands',threds='threads',swarving='swerving',eys='eyes',bredth='breadth',fryers='friars',palsey='palsy',debter='debtor',preferrs='prefers',calle='call',truely='truly',firmely='firmly',largly='largely',remissely='remissly',idlely='idly',motly='motley',strategems='stratagems',sais='says',foecundity='fecundity',atteynder='attainder',despight='despite',trapps='traps',robbs='robs',respit='respite',secundary='secondary',entituled='entitled',witts='wits',akorns='acorns',therefor='therefore',craticall='cratical',praeterpoliticall='preterpolitical',controulings='controllings',punnishment='punishment',sloath='sloth',smoaking='smoking',plonge='plunge',busling='bustling',endammaged='endamaged',sindge='singe')
# Comparative contexts individually selected. An adjacent occurrence of then may be temporal.
cmp_ends="""other employment|no more|greater|own house|love or fear|quicker mind|more easily broken|or Rite|longer|otherwise|Monarchical|no other|no more of them|rather|hearing them apart|see more|longer Law|more charged|more protection from the Commonwealth|less|higher time|other Authority|otherwise employed|less an Angel|no more is meant|sense called the Word|otherwise chosen|ordinarily of false Prophets|to confirm their calling|other Religion|more merciful|further|worse estate|further effect|no other thing|other Books|otherwise chosen|otherwise called Bishops|the Pope, more|no more improper|greater perhaps|otherwise place|otherwise used|little better|know better|wiser""".lower().split('|')
def comparison(left,right):
 l=left.strip(' ,)(').lower()
 return (any(re.search(r'\b'+p+'$',l[-58:]) for p in cmp_ends) or l.endswith(' more') and re.match(r' (?:his|her|the|a|one|any)\b',right,re.I)) and bool(re.match(r'\s+[\w(]',right)) and not right.startswith((' is he',' was,',' it is the Assembly'))
def possessive_title(s,noun,head):
 return re.sub(r'\b('+noun+r')s (?='+head+r'\b)',r'\1’s ',s,flags=re.I)
def spelling(s,loc):
 def sub(m):
  w=m[0];a=w.lower();l=s[:m.start()];r=s[m.end():]
  b=brit.get(a,modern.get(a,a))
  if a=='then' and comparison(l,r) :b='than'
  elif a=='humane' and (re.match(r' (?:minds|powers?|fear|politics|uses|nature|actions|passions|wisdom|positive|accusation|society|providence|understanding|industry|governors|jurisdiction|fancy|institution|force|life|reason|sciences|remedy)\b',r,re.I) or loc in blocks and (re.search(r'(?i)\b(?:divine,? and|some are|in him, but) $',l) or not l and r.startswith(', are those'))):b='human'
  elif a=='streight' and r.startswith(' line'):b='straight'
  elif a in ('assoon','assoone') and r.startswith(' as'):b='as soon'
  elif a=='mens' and r.startswith('’ great harms'):return 'men’s'
  elif a in ('herods','miriams','romes','sheeps') or a=='peoples' and r.startswith(' Safety') or a=='actors' and r.startswith(' word'):b=a[:-1]+'’s'
  elif a=='ilands' and l.endswith('Sommer-'):return w
  if a==b:return w
  return b.upper() if w.isupper() else upper(b) if w[0].isupper() else b
 t=word.sub(sub,s).replace('men’s’ great harms','men’s great harms')
 t=re.sub(r'\b(?:every where|any where|to morrows?|to day|what soever)\b',lambda m:m[0][0]+m[0][1:].lower().replace(' ','').replace('morrows','morrow’s'),t,flags=re.I)
 return re.sub(r'\b(him|her|my|thy|it) self\b|\b(our|your|them) selves\b',lambda m:m[0].replace(' ',''),t)
def syntax(s,ts,loc):
 pos=[t[2] for t in ts];dep=[t[4] for t in ts];head=[t[5] for t in ts]
 w=[s[i:i+n].lower() for i,n,*_ in ts]
 kids=[[] for _ in ts]
 for i,h in enumerate(head):
  if i!=h:kids[h].append(i)
 def subject(j):return any(dep[v].startswith(('nsubj','csubj','expl')) for v in kids[j])
 result=[]
 for j in range(1,len(w)-1):
  mark=w[j]
  if mark not in (',',';',':'):continue
  i=ts[j][0];l=s[:i];r=s[i+1:];a=w[j-1];b=w[j+1];p=pos[j-1];q=pos[j+1]
  if not r.startswith(' ') or a in ('”','“','(',')','etc.','c.','viz.') or b in ('“','”','(',')') or re.search(r'\d$',l):continue
  h=head[j-1];n=head[j+1]
  prev=w[max(0,j-16):j];prev=prev[max([k+1 for k,u in enumerate(prev) if u in ('.',';',':','?','!')]+[0]):]
  last=prev[prev.index(',')+1:] if ',' in prev else prev
  nexts=w[j+1:j+12]
  rule=None;rep=''
  if b in ('and','or','nor') and mark==',' and j+2<len(w):
   c=w[j+2];cp=pos[j+2]
   pair=(p in ('NOUN','PROPN','PRON','ADJ','ADV','NUM') and cp in ('NOUN','PROPN','PRON','ADJ','ADV','NUM','DET','ADP','PART')) or (p in ('VERB','AUX') and cp in ('VERB','AUX')) or dep[j+2]=='conj'
   if (pair or a==c or b=='nor' and 'neither' in last) and ',' not in prev[-8:] and c not in ('if','when','as','that','then','therefore','where','because','though','yet','so','which','who','whereas','what','how','why','whether','unless','since','after','before','consequently','thus','at','now','by','for','in','on','with','from','there','whereby','thereby','also','the','he','they','i','it','we','you','she','thou','this','his','their','its','our') and not subject(j+2) and not any(dep[k].startswith('nsubj') and head[k]>k and head[k]<j+7 for k in range(j+2,min(j+5,len(w)))):rule='pair'
   if ',' not in prev and any(x in prev for x in ('either','neither','both','between')) and len(prev)<12 and not subject(j+2):rule='correlative'
  elif b in ('than','then') and (b=='than' or comparison(l,r[5:])) and ',' not in last and not l.endswith(('also','likewise')) and mark==',':rule='comparison'
  elif b=='that' and a in ('say','says','saith','sayeth','said','saying','think','thinketh','thinks','suppose','supposed','affirm','affirmeth','believe','believeth','believed','know','knoweth','imagine','conceive','see','seen','prove','proves','proveth','proved','shew','show','showeth','showed','mean','means','meaneth','deny','denieth','understand','understood','signify','signifies','signifieth','command','commanded','answer','answered','confess','conclude','concluded','observe','observed','granted','certain','evident','manifest','plain','clear','true','false','apparent','necessary','followeth','follows','appeareth','appears','impossible','possible','is','was','be','were','are','hath','requires','requireth','so','such','namely') and mark==',' and a!='namely' and not r.startswith(' that is'):rule='complement'
  elif b=='to' and a in ('is','are','was','were','be','being','hath','ought','said','able','power','right','liberty','desire','authority','lawful','unlawful','necessary','bound','obliged','obligation','mean','means','signifies','signifieth','forbidden','commanded','permitted','forbid','sufficient','forced','willing','command') and mark==',' and j+2<len(w) and pos[j+2] in ('VERB','AUX'):rule='infinitive'
  elif dep[j-1] in ('det','amod','poss','auxpass','aux','prep','preconj') and h==j+1 and mark==',' and not (dep[j-1]=='amod' and q=='ADJ'):rule='dependent'
  elif dep[j-1]=='aux' and q=='VERB' or a=='to' and q=='VERB' or a in ('a','an','the') and q in ('NOUN','ADJ','PROPN'):rule='tight'
  elif (b in ('is','are','was','were','be','hath','have','has','shall','will','may','must','can','cannot','doth','do','does','ought','signifieth','consisteth','seemeth','signifies','maketh','makes','requireth','proceedeth','dependeth','consists','may','should','would','could') or q in ('AUX','VERB')) and mark in (',',';') and p in ('NOUN','PROPN','PRON','NUM','ADJ','VERB','ADV'):
   sv=any(dep[v].startswith('nsubj') and (head[v]==j+1 or head[v]==n and n>j) for v in range(max(0,j-22),j))
   if not any(u in prev for u in (',','which','who','whose','if','when','whereas','though','unless','whether','since','as','because','where','whom','while','whilst','after','before','having','until','till')) and a not in ('therefore','wherefore','also','again','then','first','secondly','firstly','yet','too','however','lastly','consequently','nevertheless','thus','here','likewise','indeed','otherwise','perhaps','thirdly','now','moreover','further','herein','nay','so','therein','only','rather','contrary','next','that','not','for','example','hereby','thereby','last','there','fourthly','besides','sometimes','finally','still') and (sv or b in ('is','are','was','were','hath','have','shall','may','can','must','signifieth','consisteth','signifies') and p in ('NOUN','PROPN','PRON') and len(prev)>1 and not any(pos[x]=='VERB' for x in range(max(0,j-len(prev)),j)) and prev[0] not in ('by','for','in','of','on','to','at','from','with','without','besides','and','but','or','according','concerning','upon','against','out')):
    rule='subject'
  elif b in ('of','in','by','from','for') and mark==',' and n==j-1 and dep[j+1]=='prep' and ',' not in prev and (b=='of' and p in ('NOUN','PROPN') or a in ('consisteth','consists','consist','proceedeth','proceeds','dependeth','depends','ariseth','called','made','differeth','differ','differing','springs','comes','cometh')):rule='attachment'
  elif mark==';' and b in ('because','though','although','whereas','unless','which','whereby','wherein','whereof','whose','whom','as','that','so','than','till','until','if','when','where','who','before','after','whether','while','whilst','seeing','since','otherwise','wherefore','therefore','such'):
   if b in ('wherefore','therefore','otherwise','whether','since','whereas','seeing','when','where','if','before','after','while','whilst') or ';' in w[j+1:j+10]:continue
   if b=='that' and not nexts[1:2]==['is']:continue
   if b=='so' and nexts[1:2]!=['that']:continue
   if b=='as' and nexts[1:2] not in (['if'],['that'],['also'],['for'],['well']):continue
   if b=='because' and ',' not in prev and not any(u in prev for u in ('not','never','no','neither','nor','nothing','none','only')) and len(prev)<=10 and len(prev)>=2 and not any(u in nexts for u in (',',';')):rep=''
   else:rep=','
   rule='subordinate'
  elif mark==';' and re.search(r'(?i)\b(?:as followeth|as follows|these|this|in these words|in this manner|the following)$',l) and re.match(r' (?:First|1\.|That |The first)',r):rule='explanation';rep=':'
  elif mark==':' and b in ('which','whereby','wherein','though','although','who','whose','whom') and dep[j+1] in ('nsubj','pobj','advmod','mark','poss','dobj'):rule='relative';rep=','
  if mark==',' and not rule and b in ('and','nor','or') and j+2<len(w):
   c=w[j+2];pc=pos[j+2]
   # Require direct coordination with no evidence of a third enumerand.
   z=j+2
   while z<min(j+6,len(w)-1) and pos[z] in ('DET','ADJ') and pos[z+1] in ('ADJ','NOUN','PROPN'):z+=1
   h2=head[z]
   aligned=(dep[z]=='conj' and h2==j-1 or a==c or (dep[j-1] in ('pobj','dobj','attr','nsubj') and z==j+2 and p==pc=='NOUN' and w[j-2] in ('of','between','to','in','by','for','from','with','his','any','the','a','their','our')))
   serial=dep[j-1]=='conj' or j>=2 and w[j-2]==',' or any(dep[y]=='conj' and y<j for y in kids[j-1]) or ',' in prev[-4:] and w[j-2] not in ('of','between','by','in','for','with','from') or (j+3<len(w) and w[j+3] in ('and','or','nor'))
   if aligned and not serial and not subject(z) and not any(dep[u].startswith('nsubj') and head[u]>u and head[u]<j+6 for u in range(j+2,z+1)) and c not in ('when','where','if','so','which','therefore','also'):rule='paired constituents'
  if mark in (',',';') and b in ('is','are','was','were','be','hath','may','must','can','should','shall','doth','consisteth','consists','signifieth','makes','maketh','have','has','will','cannot','lieth') and not rule:
   sv=[v for v in range(max(0,j-22),j) if dep[v].startswith('nsubj') and (head[v]==j+1 or head[v]==n and n>j)]
   if sv and p in ('NOUN','PROPN','PRON','ADJ') and not set(w[sv[-1]:j]).intersection((',',';',':','.','if','when','though','who','whose','that','which','because','where','unless','whether','whom','as','before','after','since','for','while','whilst')) and not any(dep[u] in ('advcl','relcl','acl','appos') for u in range(sv[-1],j)) and not a in ('therefore','then','now','also','yet','again','first','however','likewise','nevertheless','too','there','otherwise','only','indeed'):
    rule='governing verb'
  if b=='that' and a in ('say','saith','affirmed','affirm','judge','argue','know','prove','grant','hold','teacheth','taught','declare','declared','thinketh','see','think','appears','observed','add','maintain','concluded','answereth','found','imagine','assert','pretend','believed','showeth','show','conclude','remember','read','write','written','tell','told','presume','understood','meaneth','deny','require','persuade','believe','suppose','find','findeth','granteth','conceive','certain','probable','evident','granted','obvious','impossible') and mark==',' and not r.startswith(' that is'):rule='complement'
  if mark==',' and b=='that' and a in ('so','such') and not r.startswith(' that is'):rule='result'
  if rule:result.append((i,mark,rep,rule))
 return result

