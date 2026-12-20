from grammar import *
def finish(t,loc):
 # Matched adjuncts: keep the clause boundary, outside the closing delimiter.
 t=re.sub(r'\(([^()]{1,550}?)([,;:])\)(?![,;:?!])(?= [a-zA-Z])',r'(\1)\2',t)
 t=re.sub(r', (\([^()]+\))([,;:])',r' \1\2',t)
 t=re.sub(r', (\([^()]{1,175}\)) (?=(?:and |or |but |in |to |of |for |that |[a-z]+eth\b))',r' \1 ',t)
 t=re.sub(r'(\([^()]+\)), (?=(?:is|was|were|are|hath|will|may|can|must|shall|doth)\b)',r'\1 ',t)
 t=re.sub(r'\b(?:[Tt]is)\b',lambda m:m[0] if m.start() and t[m.start()-1]=='’' else '’'+m[0],t)
 t=re.sub(r'\b(etc|Etc)\.\.',r'etc.',t)
 t=t.replace(' Etc.',' etc.').replace('St. mark','St. Mark').replace('S. mark','S. Mark')
 t=re.sub(r'\b((?:[Ii]t|[Tt]his|[Tt]hat|[Tt]here|[Ww]hich|[Hh]e|[Ss]he|[Tt]hey|[Ww]e|[Yy]e|[Yy]ou|[Ww]ho|[Ww]hat|[Ee]very man|[Nn]o man|[Aa] man)), (is|are|was|were|will|ought|can|must|may|hath|doth|should|shall|would|could|cannot|signifieth|signifies)\b',r'\1 \2',t)
 t=re.sub(r'\b([Ss]uch (?:a |an )?[a-z]+|[Ss]o [a-z]+), (as (?:to|that|is|are|shall|will|may|can|hath|have|it|make|he|they|we)\b)',r'\1 \2',t)
 t=re.sub(r'\b([Bb]oth|[Nn]either|[Ee]ither|[Bb]etween) ((?:the |a |an |his |their |of |in |to )?[a-z]+), (and|nor|or) (?=[a-z])',r'\1 \2 \3 ',t)
 t=re.sub(r'\b([Ww]hereas|[Ff]or|[Ww]hich|[Tt]hat|[Aa]nd|[Tt]he|[Oo]f|[Tt]o) ([a-z]+), (consisteth|determineth|signifieth|lieth|implieth|followeth|maketh|causeth|dependeth|hath|is|are|can|shall|will)\b',r'\1 \2 \3',t)
 t=re.sub(r'\b([Ss]o|[Ii]n such (?:sort|manner|wise)), (that|as)\b',r'\1 \2',t)
 t=re.sub(r'\b([Tt]o (?:give|show|do|honour|take|obey|have|love|make|be|say|call|pray|profess|ask|desire|know|fear) [^,;:.!?()]{1,52}), (is|was)\b',r'\1 \2',t)
 t=re.sub(r'\b([Tt]he (?:value|worth|power|passions|name|nature|right|use|cause|meaning|end|office|duty|first|doctrine|essence|signification|command|authority|liberty|laws?|definition|reason|difference|desire|action|will|question|knowledge|object|subject|sum|origin|matter|word|opinion|reward|punishment|second|third|words|fear|prohibition|effect|violation|source|distinction|condition|purpose|strength|reasoning|act) of (?:the |a |an |this |that |all |his |their |our |each |every |any )?(?:[a-z]+ ){0,2}[a-z]+), (is|are|was|were|hath|doth|can|cannot|shall|must|consisteth|signifieth)\b',r'\1 \2',t)
 t=re.sub(r'\b([Tt]he (?:former|latter|same|first|second|third|fourth|fifth|sixth)), (is|was)\b',r'\1 \2',t)
 t=re.sub(r'\b([Ii]t is|[Tt]here is|[Tt]hat is|[Ii]t was|[Tt]here was|[Ww]e see|[Ii] say|[Tt]o say|[Tt]o believe|[Ii]t follows|[Ii]t followeth|[Ii]t appeareth), that (?!is\b)',r'\1 that ',t)
 t=re.sub(r'\b([Aa]nd|[Oo]r), (that (?:he|they|we|there|it|the|all|such|every|no)\b)',r'\1 \2',t)
 t=re.sub(r'\b([Ww]hich|[Ww]ho|[Tt]hat|[Ww]hose) (?:([a-z]+) ), (?!and|or)',r'\1 \2 ',t)
 t=re.sub(r'\b([Aa]s (?:much|many|well|soon|great|long|far|little|often|good|near|true|able|if)), as\b',r'\1 as',t)

 t=re.sub(r'\b([Tt]hose|[Ee]very|[Aa]ny|[Nn]o|[Ss]uch) (men|persons|person|man|things|thing|people|subjects|laws), (that|who|which)\b(?![^.;:]{0,42},)',r'\1 \2 \3',t)
 t=re.sub(r'\b([Tt]hose|[Tt]hey|[Hh]e|[Hh]im|[Tt]hem|[Aa]ll), (that|who|whom) (?:shall|will|have|hath|do|are|can|would|may|ought|maketh|make|believe|believeth|say|saith)\b(?![^.;:]{0,35},)',lambda m:m[0].replace(',',''),t)

 t=re.sub(r'(?<=\w), (than|as well as) (?=the |his |their |one |any |a |an )',r' \1 ',t)
 t=re.sub(r'(?<=[a-z]) (;|,|\.)',r'\1',t)
 t=re.sub(r'\b([Ff]or example) (if |when |suppose |where |there |he |the )',r'\1, \2',t)
 t=re.sub(r'\b([Tt]hat|[Ww]hich) is to say,? (?!that is)',r'\1 is to say, ',t)
 t=re.sub(r'\b([Tt]he|[Aa]) (\w+) (?:of (\w+)); (is|are)\b',r'\1 \2 of \3 \4',t)
 t=re.sub(r'\b([Aa]nd|[Ff]or|[Bb]ut|[Ii]f|[Oo]r|[Ww]hen|[Tt]hat|[Yy]et|[Aa]s|[Tt]hough|[Ss]o|[Ww]hether), (?:that|when|if) ',lambda m:m[0].replace(',',''),t)
 return t
# Final phrase-level decisions after reading each passage. Lexical audit rejects changed wording.
def local(t,loc):
 patches={
 ('introduction',2):[('within; why','within, why'),('wheels as doth','wheels, as doth'),('heart, but','heart but'),('the nerves, but','the nerves but'),('the joints, but','the joints but'),('state, (in Latin civitas) which','state (in Latin civitas), which'),('and in which, the','and in which the'),('are the nerves, that','are the nerves that'),('natural; the wealth','natural; the wealth'),('members, are','members are'),('salus populi (the people’s safety) its','salus populi (the people’s safety), its'),('by whom all things needful for it to know, are','by whom all things needful for it to know are'),('let us make man','Let us make man'),('the creation.','the Creation.')],
 ('ch01',3):[('first singly, and','first singly and'),('in train, or','in train or'),('appearance, of','appearance of'),('quality, or','quality or'),('body; and by diversity of working,','body and by diversity of working')],
 ('ch06',4):[('in animals, two','in animals two'),('called vital; begun','called vital, begun'),('imagination: the other','imagination; the other')],
 ('ch13',3):[('equal, in','equal in'),('body, and mind','body and mind'),('as that though','as that, though'),('another; yet when','another, yet when'),('man, and man','man and man'),('man, is not','man is not'),('considerable, as','considerable as'),('benefit, to which','benefit to which'),('machination, or','machination or'),('others, that are','others that are')],
 ('ch13',9):[('pleasure, (but on the contrary a great deal of grief)','pleasure (but on the contrary a great deal of grief)'),('value him, at','value him at')],
 ('ch13',13):[('such a war, as','such a war as'),('every man, against','every man against'),('battle only, or','battle only or'),('fighting; but','fighting, but'),('tract of time, wherein','tract of time wherein'),('nature of war; as','nature of war as'),('weather, lieth','weather lieth'),('rain; but','rain, but'),('together: so','together, so')],
 ('ch13',15):[('every man; the same','every man, the same'),('the time, wherein','the time wherein'),('strength, and their','strength and their'),('industry; because','industry, because'),('and which is worst of all,','and, which is worst of all,'),('fear, and danger','fear and danger')],
 ('ch14',6):[('By liberty, is','By liberty is'),('impediments, may','impediments may'),('would; but','would, but'),('judgement, and','judgement and')],
 ('ch14',8):[('precept, or','precept or'),('to do, that, which','to do that which'),('to omit, that, by','to omit that by'),('subject, use','subject use'),('jus, and lex, right and law; yet','jus and lex, right and law, yet'),('to do, or','to do or'),('determineth, and','determineth and'),('right, differ','right differ'),('obligation, and','obligation and')],
 ('ch17',4):[('liberty, and dominion','liberty and dominion'),('others), in','others) in'),('commonwealths), is','commonwealths) is')],
 ('ch17',23):[('power, as may','power as may'),('foreigners, and the','foreigners and the'),('industry, and by','industry and by'),('contentedly; is','contentedly, is'),('man, or upon','man or upon'),('one man, or assembly','one man or assembly'),('own, and acknowledge','own and acknowledge'),('person, shall','person shall'),('act, or cause','act or cause'),('judgements, to','judgements to'),('consent, or','consent or'),('them all, in','them all in'),('myself, to','myself to'),('man, or to','man or to'),('one person, is','one person is'),('Leviathan or rather','Leviathan, or rather'),('we owe under','we owe, under')],
 ('ch32',5):[('power, and the duty','power and the duty'),('hitherto, from','hitherto from')],
 ('ch46',4):[('reasoning, from','reasoning from'),('anything, to','anything to'),('properties; or from the properties, to','properties or from the properties to'),('matter, and human','matter and human'),('effects, as','effects as')],
 ('ch08',2):[('intellectual, and','intellectual and')],('ch13',2):[('felicity, and','felicity and')],('ch37',2):[('miracles, and','miracles and')],('ch45',2):[('daemonology, and','daemonology and')],('ch46',2):[('philosophy, and','philosophy and')],('review',1):[('review, and','review and')]}
 for a,b in patches.get(loc,[]):t=t.replace(a,b)
 if loc==('ch14',8):t=t.replace('right and law; yet','right and law, yet')
 if loc==('ch17',23):t=t.replace('great Leviathan or rather','great Leviathan, or rather').replace('mortal god, to which we owe, under the immortal God,','mortal god, to which we owe, under the immortal God,')
 if loc==('dedication',3):t=t.replace('Mr Sidney','Mr. Sidney')
 if loc==('ch13',15):t=t.replace('condition, there','condition there')
 if loc==('ch42',101):t=t.replace('a purse, (','a purse (').replace('Iscariot;)','Iscariot);')
 if loc==('ch08',39):t=t.replace('white-nesse','White-nesse').replace('round-nesse','Round-nesse')
 if loc==('ch34',34):t=t.replace('“in the resurrection','“In the resurrection')
 if loc==('ch44',57):t=t.replace('“the fire shall','“The fire shall')
 if loc==('ch42',103):t=t.replace('“even so hath','“Even so hath')
 if loc==('ch42',174):t=t.replace('“the civil power','“The civil power')
 if loc==('ch42',140):t=t.replace('“i know','“I know')
 if loc==('ch36',14):t=t.replace('“every man','“Every man')
 return t
