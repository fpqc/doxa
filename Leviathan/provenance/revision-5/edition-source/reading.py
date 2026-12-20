spell={'priviledge':'privilege','setling':'settling','appollo':'apollo','syriacke':'syriac','freegift':'free gift','hoodwinkt':'hoodwinked','overchargd':'overcharged','punisht':'punished','idolator':'idolater'}
for a,b in [('Appollo','Apollo'),('afrique','Afrique'),('pompeian faction','Pompeian faction'),('syriacke','Syriac'),('freegift','free gift'),('hoodwinkt','hoodwinked'),('punisht','punished'),('overchargd','overcharged'),('idolator','idolater')]:
 allhits(r'\b'+re.escape(a)+r'\b',b,'name or spelling')
for k,n,a,b in [
 ('ch01',6,'brain and heart causeth','brain and heart, causeth'),
 ('ch01',6,'striking the eye, makes','striking the eye makes'),
 ('ch06',19,'from hindering, and troubling','from hindering and troubling'),
 ('ch13',4,'equally bestows on all men, in those things','equally bestows on all men in those things'),
 ('ch14',59,'without assurance of pardon is','without assurance of pardon, is'),
 ('ch14',59,'The same is also true, of','The same is also true of'),
 ('ch18',41,'But a man may here object, that','But a man may here object that'),
 ('ch18',41,'sovereign assembly, attribute','sovereign assembly attribute'),
 ('ch18',41,'the greatest, that in any','the greatest that in any'),
 ('ch18',41,'the miseries, and horrible calamities, that','the miseries and horrible calamities that'),
 ('ch18',41,'in whose vigour, consisteth','in whose vigour consisteth'),
 ('ch18',41,'that unwillingly contributing','that, unwillingly contributing'),
 ('ch26',28,'manifest signs, that','manifest signs that'),
 ('ch26',28,'when they have, or think they have force','when they have, or think they have, force'),
 ('ch26',28,'without, or against','without or against'),
 ('ch26',28,'the ignorance, and security','the ignorance and security'),
 ('ch26',28,'they do not consider, by whose','they do not consider by whose'),
 ('ch42',7,'a person, (as I have shown before, [Chapt. 16.].) Is he','a person (as I have shown before [Chapt. 16]) is he'),
 ('ch42',7,'in the office of preaching, and teaching','in the office of preaching and teaching'),
 ('ch46',4,'from the rising, setting, and moving of the sun and stars, in divers parts of the heavens,','from the rising, setting, and moving of the sun and stars in divers parts of the heavens,'),
 ('review',12,'they that heard it, did not kill him','they that heard it did not kill him'),
 ('review',12,'and which is the principal point,','and, which is the principal point,')]:
 change((k,n),a,b,'paragraph reading')


# Final review of both ends of the remaining appositions and citation boundaries.
allhits('which, in sum is','which, in sum, is','paired summary')
for k,n,a,b in [
 ('ch29',25,'that is, killing of a tyrant is lawful','that is, killing of a tyrant, is lawful'),
 ('ch32',5,'has made so that is to say','has made so, that is to say'),
 ('ch45',9,'phantasms that is, idols of the brain','phantasms, that is, idols of the brain'),
 ('ch42',12,'me, (so saith our Saviour) I send','me (so saith our Saviour), I send'),
 ('ch42',167,'“But, (saith he) the pope','“But (saith he) the pope'),
 ('ch35',21,'the temple, (God’s house) a holy house','the temple (God’s house), a holy house'),
 ('ch38',31,'our Saviour, who having cured','our Saviour, who, having cured'),
 ('ch12',48,'sons of Samuel, (1 Sam. 8:3) being','sons of Samuel (1 Sam. 8:3), being'),
 ('ch42',47,'great, (as we may read in Gal. 2:11) yet','great (as we may read in Gal. 2:11), yet')]:
 change((k,n),a,b,'paired reading')
for k,n in [(8,36),(12,47),(20,28),(26,26),(33,10),(33,12),(34,25),(34,34),(35,14),(36,14),(36,20),(37,17),(38,29),(39,6),(40,26),(42,40),(42,90),(42,96),(42,102),(42,114),(42,116),(42,128),(42,134),(44,14),(44,36),(44,40),(45,9)]:
 loc='ch%02d'%k,n
 for m in re.finditer(r'([,:;]) (\([^()]{1,46}\)) ',blocks[loc]):
  a,b=m.span()
  if not re.search(r'\d|verse the fift',m[2]) or any(a<j and i<b for i,j,*_ in decisions[loc]):continue
  mark='' if k in (8,12) or (k,n) in [(36,14),(42,96),(42,102)] else m[1]
  stage(loc,a,b,' '+m[2]+mark+' ','reference boundary')
for k,n,p in [(31,49,'that which in honour'),(42,128,'which is the signification'),(45,17,'that is to say, of ejection'),(46,30,'I mean not the earth'),(46,73,'such as the fathers'),(47,6,'considering the desire')]:
 loc='ch%02d'%k,n
 idx=blocks[loc].index(', ('+p)
 stage(loc,idx,idx+1,'','host sentence')

