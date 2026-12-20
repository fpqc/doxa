# Whole-passage adjustments and internal concordance.
repairs={'transferring or right':('transferring of right','XIV, blocks 22, 23 and 27 repeat transferring of right. The preceding pair of gerunds governs right.'),'as my be made appear':('as may be made appear','The possessive cannot govern be. The same passive occurs with unless it be made appear. Restore the missing a.')}
for a,(b,why) in repairs.items():
 for loc,s in blocks.items():
  if a in s:
   m=s.index(a)+3 if a.startswith('as ') else s.index(a)+13
   add(loc,m,'my' if a.startswith('as ') else 'or','may' if a.startswith('as ') else 'of','correction')
for loc,s in blocks.items():
 if loc==('ch09',6) or tag(nodes[loc])=='blockquote':continue
 for m in re.finditer(r'\b(?:no where|thy self|self conceit|it self)\b',s,re.I):add(loc,m.start(),m[0],m[0].replace(' ','-' if m[0].lower()=='self conceit' else ''),'lexical compound')
 for m in re.finditer(r'\bnamely (?=\w)|\bthat is (?=pulchrum|imagination of|desire of power|agitated|than all|between “|to abstain|their passions|of dictators|by the submission|is approved|to pry|the person of God|to winning|a witness|to consider the meaning|that their sins|to teach the people|by the authority|the making of him|to use his|to appoint judges|to be king|to make laws|to put men in mind|corrupt and generate|that have some|his life\)|shall I not|to usurp|to do what the Ro)',s):
  add(loc,m.end()-1,'',',','reformulation')
 for m in re.finditer(r'\b(?:that, which|one, and the same|nothing else, but|no other, but|as well, as|such, as|so much, as|no more, but|nothing, but|those, who|those, whom|they, that|he, that|him, that|them, that)\b',s,re.I):
  i=s.index(',',m.start());pre=s[max(0,i-18):i].lower()
  if re.search(r'(?:like|said|unto|by|to|of|with|from|for|against|in|than|all|is|on|called|are|but|do|doth|did|resisting|undo) (?:them|him|those|that|he|they)$',pre) or m[0].split(',')[0].lower() in ('nothing else','one','no other','as well','so much','no more','nothing','such'):add(loc,i,',','','integrated complement')
for pair in '''A frenchman|A Frenchman
the old, nor New Testament|the Old, nor New Testament
Religion superstition|Religion, superstition
Glory vainglory|Glory, vainglory
Sudden glory laughter|Sudden glory, laughter
Sudden dejection weeping|Sudden dejection, weeping
Shame blushing|Shame, blushing
Emulation envy|Emulation, envy
a light, or colour figured|a light or colour figured
of nerves, and other strings, and membranes|of nerves and other strings and membranes
sense; and consisteth|sense and consisteth
such other qualities, as|such other qualities as
are they anything else, but|are they anything else but
call sense; (for|call sense. (For
a man’s mind, which hath not|a man’s mind which hath not
in the taste and touch; or|in the taste and touch, or
and the like voluntary motions, depend|and the like voluntary motions depend
of whither, which way, and what; it|of whither, which way, and what, it
And because the constitution of a man’s body is in continual mutation;|And because the constitution of a man’s body is in continual mutation,
consent, in the desire|consent in the desire
by either more potent objects; or|by either more potent objects or
that is it, which he|that is it which he
and the later, that, which|and the later, that which
as that, though|as that, though
which equal time, equally bestows|which equal time equally bestows
From this equality of ability, ariseth|From this equality of ability ariseth
endeavour to destroy, or subdue|endeavour to destroy or subdue
to dispossess, and deprive|to dispossess and deprive
Right is laid aside, either|Right is laid aside either
By transferring; when|By transferring, when
a declaration, or signification|a declaration or signification
or renounceth it; it|or renounceth it, it
to have abandoned, or transferred|to have abandoned or transferred
to aim thereby, at|to aim thereby at
by words or other signs, seem|by words or other signs seem
the effect of the wine, does|the effect of the wine does
the promise of good, bind|the promise of good bind
before any king, or civil sovereign|before any king or civil sovereign
embraced, and publicly allowed|embraced and publicly allowed
the former (which is translated sin), signifieth|the former (which is translated sin) signifieth
the two later (which are translated crime), signify|the two later (which are translated crime) signify
From diffidence war|From diffidence, war
no reason for any one, to devest|no reason for any one to devest
the laws of honour, that is to abstain|the laws of honour, that is, to abstain'''.splitlines():
 a,b=pair.split('|')
 if a!=b and a in S:literal(a,b,'local reading')
# Avoid dividing a head from its explicitly integrated subordinate construction.
for loc,s in blocks.items():
 for m in re.finditer(r'\b(?:to the end|in order|so far|in so much|insomuch|so long|so soon|so often|as soon|as far|rather|better|greater|more|less|other|otherwise|different|no sooner), (?:that|to|as|than|from)\b',s,re.I):
  a,b=m[0].lower().split(', ')
  if (a in ('to the end','insomuch','in so much') and b=='that') or (a=='in order' and b=='to') or (a in ('so far','so long','so soon','so often','as soon','as far') and b=='as') or b=='than':add(loc,m.start()+len(a),',','','comparison or purpose')
# Explicit exceptions from the second reading.
for k,n,i in [('ch26',46,93),('ch24',8,621),('ch08',36,1615)]:
 plans[k,n].pop(i,None)



for k,n,i in [(17,23,1622),(47,39,1589),(5,27,847),(29,26,375),(42,119,2030),(42,157,117),(46,69,625),(46,62,1392),(26,47,98),(28,51,570)]:
 plans['ch%02d'%k,n].pop(i,None)
for a,b in [('the son of nun','the son of Nun'),('except enos and elias','except Enos and Elias'),('some elias','some Elias'),('them elias','them Elias'),('to lot (Gen.','to Lot (Gen.'),('which being apt to slip','which, being apt to slip'),('metaphors, and senseless','metaphors and senseless'),('a man’s dream, from his waking thoughts, is','a man’s dream from his waking thoughts is')]:
 if a!=b:literal(a,b,'local reading')
for i in (76,273,354,583):
 loc,a=hits[i];add(loc,a,',','','predicate cohesion')
for i in (284,582):
 loc,a=hits[i];plans[loc].pop(a,None)
# Compact, unambiguous patterns. Offsets identify only the internal punctuation.
basic=[
 (r'\b(?:the )?(?:knowledge|nature|power|right|cause) of (?:the )?(?:\w+ ){0,2}\w+(,) (?:is|was|must|hath)\b','predicate cohesion',''),
 (r'\b(?:he|she|they|we|i|it) (?:affirmeth|affirms|believe|believeth|declare|declareth|think|know)(,) that (?!is\b|which\b)','content clause',''),
 (r'\b(?:the question|the doubt|the controversy) is(,) whether\b','indirect question',''),
 (r'\b(?:proceedeth|proceeds|ariseth)(,) from\b','prepositional complement',''),
 (r'\b(?:he|she|it) \w+eth(,) (?:and|or) \w+eth\b','shared predicate',''),
 (r'\b(?:neither|either) by \w+([,;]) (?:nor|or) by\b','paired conjunction',''),
 (r'\bso (?:great|small|little) (?:a |an )?\w+(,) as\b','degree',''),
 (r'\b(?:greater|less|better|worse|more) \w+(,) than\b','comparison or purpose',''),
 (r'^(?:he|she|they|we|i) (?:\w+ed|did) (?:the |a )?\w+(;) because\b','dependent cause',''),
 (r'^(?:though|although) [^,.;:!?]{2,90}(;) yet\b','concession',','),
 (r'\b(?:endeavoureth|endeavoured|endeavours|obliged|compelled|obligeth him)(,) to \w+','infinitive',''),
 (r'(?:^|[.?!] )(?:he|she|they|we|and) therefore(,) (?:\w+ed|he|she|they|we)\b','integrated adverb',''),
 (r'^every( )one (?:\w+eth|shall|must)\b','indefinite pronoun',''),
 (r'\bself( )conceit\b','lexical compound','-'),
 (r'\bit( )self\b','lexical compound',''),
 (r'^the knowledge of [^.;:,]{1,60}(,) is\b','predicate cohesion',''),
 (r'\bis not \w+ed [^.;:,]{1,80}(;) because\b','dependent cause',''),
 (r'\bhe that (?:would|shall|will) \w+ the \w+(,) must\b','predicate cohesion',''),
 (r'\b(?:examine|consider|considereth|examineth)(,) not only\b','content clause',''),
 (r'\bnot only the \w+(?: it self| itself)?(;) but also\b','paired conjunction',''),
 (r'\bthe circumstances(,) that (?:accompanied|attended)\b','integrated complement','')]
def simple(s):
 for p,why,b in basic:
  for m in re.finditer(p,s,re.I):yield m.start(1),m[1],b,why
for loc,s in blocks.items():
 if loc!=('ch09',6):
  for i,a,b,why in simple(s):
   if not any(j<=i<j+len(old) for j,(old,*_) in plans[loc].items()):add(loc,i,a,b,why)

plans['ch24',8].pop(621,None)

for loc,s in blocks.items():
 if loc==('ch09',6):continue
 for m in re.finditer(r'\b(?:this, or that|one, or a few|true, or false|man, or assembly|him, or them|himself, and his (?:apostles|seed|posterity|heirs)|Saviour, and his apostles|Christ, and his (?:apostles|disciples)|Moses, and the high priests|baptism, and the Lord’s Supper|apostles, and their successors|of nature, and the (?:civil law|civil laws|laws of our several|laws of the church))\b',s):
  add(loc,s.index(',',m.start()),',','','binary coordination')
for a,b in [('the civil law, contain each other','the civil law contain each other'),('and his apostles, left not new','and his apostles left not new')]:
 if a in S:literal(a,b,'predicate cohesion')
