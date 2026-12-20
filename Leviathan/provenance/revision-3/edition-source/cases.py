from corpus import *
import gzip
analysis={}
with gzip.open(src/'analysis.json.gz','rt') as file:
 for line in file:
  loc,ts=json.loads(line);analysis[tuple(loc)]=ts
assert list(analysis)==list(blocks)
def upper(w):return w[:1].upper()+w[1:]
def vocab(s):return {w.lower():w for w in s.split()}
names=vocab("""Aaron Moses Saul Ezekiel Salomon Bethany Reuben Levi Samson Eli Joshua Ishmael Tertullian Pilate Pontius Plato Euripides Socrates Hippocrates Euclid Alexander Mahomet Papist Rome Achilles Aeneas Bithynia Canaanite Carthage Goths Tacitus Pliny Plutarch Virgil Platonists Olympian Epictetus Augustine Augustin Lutheran Nazarenes Samaritans Catholicism Mediator Emanuel Behemoth Jerusalem Ananias Constantine Frederick Salomon Peru Bedlam Lepanto Pompey Gehenna Abbadon Abdera Abdias Abiathar Abihu Abimelech Abiram Abirom Abner Abraham Achan Adam Adrian Aeolus Agar Agenor Aggeus Agur Ahab Ahijah Alexander Alexandria Alexandrians Amaziah Ambarvalia Ambrose America Ammon Ammonites Amos Amsterdam Andrew Andromeda Antichrist Antioch Apollo Apollos Appollo Arabia Arcadia Aristotle Aristotelian Arnon Arrian Asia Assyria Assyrians Athaliah Athens Athenian Athenians Augustus Azariah Baal Baalam Baalim Babel Babylon Babylonian Bacchus Barnabas Barabbas Beckett Beda Beelzebub Bellarmine Bernard Bersabee Bethel Bethlehem Beza Britain British Caesar Caesars Caiphas Caius Cajus Cain Caligula Calvin Canaan Canaanites Canterbury Caracalla Carchemish Carneades Cassii Cato Caucasus Cephas Cerberus Ceres Chaldea Chaldeans Charlemain Charlemaine China Christ Christian Christians Christianity Christendom Chuza Cicero Cilicians Circaean Coke Constantinople Corah Corinth Corinthians Cornelius Cosbi Crete Cretians Crispus Crooke Cyprian Cyrene Cyrenians Damasus Damascus Dan Daniel Dathan David Delos Delphi Demetrius Diana Domitian Dutch Eden Edward Egeria Egypt Egyptian Egyptians Eleazar Eliah Elijah Elisha Elizabeth Endor England English Enoch Ephesus Ephesians Ephraim Esau Esay Esdras Esther Europe Exekiel Ezekiel Ezra France Francis French Gabriel Gadites Galatians Galilee Gath Geneva German Germans Germany Gideon Gilead Gilgal Godolphin Gomorrah Goshen Gracchus Grecian Grecians Greece Greek Greeks Gregory Hagar Ham Hashabiah Hebrew Hebrews Hebronites Henry Hercules Herod Hesiod Hezekiah Hilkiah Hinnon Hobbes Holland Homer Horeb Hosea Hulda Hydra Hyperbolus Iconium India Isaac Isaiah Iscariot Israel Israelite Israelites Italy Jabeth Jacob Jairus Jakeh James Japan Jason Jehovah Jehdo Jehoiada Jehosaphat Jehu Jeptha Jeremiah Jeremias Jericho Jeroboam Jerome Jerusalem Jesus Jethro Jew Jewish Jews Joanna Joash Job Joel John Jonas Jonathan Jordan Joseph Josephus Joshua Josiah Josias Juda Judah Judas Jude Judaea Judea Judith Julius Jupiter Justinian Keilah Lacedaemonians Lacedemonians Laodicea Latin Latins Lateran Lazarus Lebanon Lemuel Leo Levi Levites Leviathan Litleton Littleton Livy London Luca Lucca Lucius Luke Lydia Lycaeum Magdalen Malachi Malmesbury Mamometan Manaen Manasses Manasseh Marcellinus Marcus Marius Martha Mary Matthew Matthias Maximus Medea Messiah Messias Micaiah Michael Michaiah Miriam Misenum Moab Moloch Mordecay Moreh Naaman Nadab Nahash Nahum Nathan Navarre Nazareth Necho Nehemiah Nero Niger Ninivy Noah Numa Obadiah Oberon Othoniel Ozias Palestine Paris Paul Pazzi Peleus Perez Persia Persian Peter Phaenicia Pharaoh Pharisee Pharisees Philadelphus Philip Phillipi Philistines Philo Phinehas Phoebus Phormio Plato Platonic Pompilius Proculus Prometheus Ptolemaeus Ptolemy Publicola Quirinius Ramoth Rehoboam Rimmon Roman Romans Rome Romulus Rufus Ruth Sadduces Salamis Samaria Samaritan Samaritans Samuel Satan Saul Scanderbeg Scipio Scotland Selden Serveiah Shiloh Shishak Sicily Sichem Sidney Simon Sinai Sodom Solomon Sommer Sophoniah Spain Spanish Sparta Stephanus Steven Suarez Susanna Switzers Sylla Syria Syrian Syrians Tartarus Theodosius Thessalonica Thessalonians Thomas Tiberius Timothy Titus Tobias Uriah Ursinicus Uzzah Varro Venice Venus Virginia William Zacchaeus Zacharias Zachary Zadoc Zadok Zedekiah Zeno Zimri Zion
Bible Scripture Scriptures Gospel Genesis Exodus Leviticus Deuteronomy Ecclesiastes Ecclesiasticus Passover Sabbath Gentiles Gentile Trinity Satan Almighty Saviour
Pentateuch Talmud Magi Presbyterians Plutarch Aristotle Aristotelians Catholics Catholic Whitsunday Epicurus Papists Lutheran Protestant Protestants Turks Turkes Plato Epicureans Stoics Jacobites Switzers Machiavel Arius Arians John Baptist Testament Mr Mrs Dr St""")
foreign='''Salus populi|Nosce teipsum|Nosce te ipsum|Philosophia prima|De jure divino|Jure divino|Jure civili|Jure naturali|Jus naturale|Lex naturalis|Jus civile|Lex civilis|De facto|In foro interno|In foro externo|Foro interno|Foro externo|Summum bonum|Bonum pulchrum|Eo instante|Salus populi suprema lex|Jus gentium|Nunc-stans|Hic-stans|De cive|De regno|per se|Ad hominem|Ex Judais|Meum et tuum|De corpore|Salus|Civitas|Reminiscentia|Phantasia|Ratiocinatio|Rationes|Oratio|Oratio interna|Voluntas|Volitio|Deliberatio|Dictum|Pulchrum|Turpe|Bonum|Malum|Jucundum|Molestum|Finis ultimus|Felicitas|Potestas|Auctoritas|Persona|Prosopon|Ecclesia|Kleros|Kleronomia|Sacerdotium|Douleia|Latreia|Diakonos|Paracletus|Regnum|Dominus|Infernus|Petrus|Logos|Zogria|Ferculum|Pisteno|Prosopolepsia|Makarismos|Cheirotonesantes|Antichristos|Ekklesian|Nomos|Scientia|Meritum|Peccatum|Sapientia|Prudentia|Versutia|Solertia|Aitia|Energumeni|Epiousios|Periousios|Proestotes|Civili|Episcopus|Spiritati|Deus|Excommunicationis|Viventem|Sive|Juvando|Aeternum|Appellatio|Nomina|Aruspicina|Gratia|Sponsores|Varones|Berones|Marchiones|Barones|Substantia|Rex|Dico|Libertatis|Polin|Philosophia|Civitatis|Presbuterous|Theou|Peculium|Orme|Aphorme|Servire|Servare|Juris|Legitima|Deos|Alienos|Finem|Jubeo|Justitia|Crimen|Crimina|Solus|Creatur|Sustineo|Injungo|Sagacitas|Habebis|Sermo|Regis|Sanctorum|Judicis|Versura|Concio|Dadochoi|Sacerdotes|Aposunagogon|Poiein|Latris|Pneuma|Vulgata|Sine qua non|Ens|Causa|Summum|Bonum|Judicia|Cujus|Tuum|Meum|Petra|Ecclesiae|Deorum|Legibus|Diabolus|Persona civilis|Consilium|Considium|Spiritus|Leiturgy|Omnem|Alteri|Cerno|Hyssopo|Vocabulum|Gomes|Eis|Skotos|Eido|Autoispresbuterous|Ennomos|Sugkechumene|Kuriake|Haereticis|Haeresis|Viventis|Quis|Aletheian|Amartema|Egklema|Lumen|Vades|Praedes|Fidejussores|Conditio|Majestas|Majestatis|Cras|Divino|Concessi|Actus|Tibi|Parlamentum|In ordine ad spiritualia'''.split('|')
foreign=[w for w in foreign if w not in ('Persona','Gratia','Eis','Sermo','Ens','Causa','Petra','Quis','Lumen','Leiturgy','Sine qua non','Salus')]
foreign.extend('jus lex jus gentium de facto de jure'.split()[:2])
latin=re.compile(r'(?<![\w-])(?:'+'|'.join(sorted(foreign,key=len,reverse=True))+r')(?![\w-])',re.I)
phrases='''Holy Ghost|Holy Ghost’s|St. Mark|Old and New Testament|Old and New Testaments|New and Old Testament|Book of Common Prayer|Holy Bible|Acts of the Apostles|St. John|Last Supper|Lord Jesus Christ|Holy Spirit|Holy Scripture|Holy Scriptures|Holy Writ|Old Testament|New Testament|Red Sea|St Paul|Green Dragon|Church of England|Church of Rome|Roman Empire|Roman Church|Roman Catholic|Roman Catholics|Catholic Church|Ten Commandments|Lord’s Supper|Lord’s Prayer|Lord’s Day|Son of God|Son of Man|Holy One|Holy Land|Most High|Holy Trinity|Acts of the Apostles|Books of Moses|Book of Job|Book of Judges|Book of Kings|Book of the Law|Book of Psalms|Book of Genesis|Book of Revelation|King of Kings|Lord of Lords|King of the Jews|Great Britain|Tower of Babel|Mount Sinai|Mount Horeb|Mount Zion|Sea of Galilee|House of Commons|House of Lords|Long Parliament|High Court of Parliament|General Council of|Council of Trent|Council of Nice|Council of Constance|Day of Judgement|Christian Commonwealth of England|Mosaic Law|State of Rome|Eternal Father|God the Father|God the Son|Virgin Mary|John the Baptist|Holy City|Heavenly Father|God Almighty|Church of Scotland|Privy Council|St. Paul’s Churchyard|Thou shalt not kill'''.split('|')[:-1]
phr=re.compile(r'\b(?:'+'|'.join(re.escape(p) for p in sorted(phrases,key=len,reverse=True))+r')\b',re.I)
phmap={p.lower():p for p in phrases}
abbreviations=set('gen exod levit lev num numb deut josh judg sam chron chro ps psal prov eccl isa jer jerem ezek dan hos mal mat matt matth mar luk joh act rom cor gal eph ephes phil col thess thessal tim tit heb pet apoc rev zach chap ch chapt ver vers viz etc mr st dr epist lib cap'.split())
word=re.compile(r'[^\W\d_]+',re.U)
def namespan(s):
 d={}
 for m in phr.finditer(s):
  for u in word.finditer(phmap[m[0].lower()]):d[m.start()+u.start()]=u[0]
 return d
def is_start(s,i):
 left=s[:i].rstrip()
 if not left:return True
 if left.endswith(('“','‘')):
  p=left[:-1].rstrip()
  return not p or p.endswith(('.','?','!',':',';')) or bool(re.search(r'(?i)\b(?:said|saith|say|says|saying|answered|written|spake|thus|words|read|writeth),?$',p))
 left=left.rstrip('”’)]')
 if left.endswith(('!','?')):return True
 if not left.endswith('.'):return False
 last=re.search(r'(\w+)\.$',left)
 if not last:return True
 if re.search(r'\d+:\d+\.$',left) and not s[i].isupper():return False
 v=last[1]
 if v.lower()=='act' and not s[i].isdigit():return True
 if v.lower() in abbreviations or v in ('S','D','B','C','L','V') or v.isdigit() and re.search(r'\d\.\s?\d+\.$',left) and s[i].islower():return False
 return True
def cap(s,loc,kind='p'):
 spans=namespan(s)
 def edit(m):
  i=m.start();w=m[0];a=w.lower();l=s[:i].rstrip();r=s[m.end():];start=is_start(s,i)
  if i in spans:return spans[i]
  if a=='i':return 'I'
  if a in ('s','st','mr','dr') and r.startswith('.') and w[0].isupper():return w
  if a in ('mark','john','peter','paul','luke','james','mat','matt','matth','matthew','mar','jer','jerem','greg','joh','tim','jud','judg','thess','acts','math','phil','judith','sam','baruch','eccle','ezra','mal','prov','heb') and re.search(r'(?i)\b(?:st\.|s\.|saint|apostle|prophet|book of|gospel of)$',l):return upper(a)
  if a=='innocent' and l.lower().endswith('pope'):return upper(a)
  if a=='king' and r.startswith(' of kings'):return 'King'
  if a=='testament' and i not in spans and not start:return 'testament'
  if a in ('mark','innocent','gregory','greg','clement','martin','alexander','thomas') and re.search(r'(?i)\b(?:s\.|st\.|saint|pope|bishop|king|cardinal)$',l):return upper(a)
  if a in ('gen','sam','tim','joh','mat','matth','matt','mathew','mark','isa','math','judg','psal','cor','eph','ephes','rom','deut','rev','pet','gal','levit','acts','heb','exod','jerem','tit','prov','thess','zach','ezek','dan','mal','col','judges','chron','epist','jer','mar','gen','eccles','thessal','genes','exod','psalms','chro','luk','act','phil') and re.match(r'\.? *[0-9]',r):return upper(a)
  if a=='act' and r.startswith('.') and not re.match(r'\. *[0-9]',r):return upper(a) if start else a
  if a=='mark' and re.search(r'(?i)\b(?:according to|evangelist|gospel of|written by)$',l) and w.istitle():return 'Mark'
  if a in ('latin','greek','roman','christian') and w.islower() and not start:return upper(a)
  if a in ('one','two','three','four','five','six','seven','eight','nine','ten') and re.search(r'(?i)\b(?:first|second|third|fourth) book of$',l):return upper(a)
  if re.search(r'\b(?:chapter|part|chap\.|book)\s*$',l,re.I) and re.fullmatch('[IVXLCDM]+',w):return w
  if a in ('s','c','d','v','t','b') and r.startswith('.') and w.isupper():return w
  if a in abbreviations and r.startswith('.') and (w[0].isupper() or re.match(r'\.\s*\d',r)) and a not in ('etc','viz','ver','vers','chap','ch','lib','cap'):return upper(a)
  if a in names and (w[0].isupper() or a in ('latin','greek','english','hebrew','christian','christians','christ','jesus','christianity','french','roman','jewish','moses','aristotle','gentiles','israel','jews','scripture','scriptures','godolphin','christendom')):return names[a]
  if a=='god' and l.lower().endswith('mortal') and not l.lower().endswith('immortal'):return 'god'
  if a=='saviour' and re.search(r'(?i)\b(a|another|every|any)$',l):return 'saviour'
  if a in ('god','lord','saviour','redeemer','creator','messiah','christ','father','son'):
   if a=='god' and (re.search(r'(?i)\b(?:a|another|every|any|some|each|false|strange|heathen|his own|their own)\s*$',l) or re.match(r' of (?:the )?(?:wine|war|love|music|woods|sea|heathen|gentiles|dreams|riches|lightning|thunder|poetry|merchants|thieves|rivers)\b',r,re.I)):return upper(a) if start else a
   if a=='god' or a in ('lord','redeemer','creator') and w.istitle() and not re.search(r'(?i)\b(?:a|every|any|other|temporal|civil|feudal)$',l) or a in ('father','son') and re.search(r'(?i)\b(?:my|the|his|our|your|heavenly|one|only|begotten)$',l) and w.istitle() and loc[0]>='ch32' and re.search(r'(?i)\b(?:christ|jesus|god|heaven|ghost|trinity|saviour)\b',s[max(i-90,0):i+95]):return upper(a)
  if a in ('king','queen','pope','bishop','cardinal','duke','emperor','archbishop','prince','saint','mount','sir','prophet','doctor','captain') and (re.match(r' (?:of (?:England|Rome|France|Spain|Israel|Judah|Egypt|Babylon|Jerusalem|Assyria|Scotland)|the Great)\b',r) or r.strip().split(' ',1)[0].strip('.,;:’').lower() in names):return upper(a)
  if a in ('kings','judges','chronicles','acts','numbers','proverbs','revelation','psalms','psalm','lamentations','song','wisdom','mark','james','canticles','colossians','philippians','tobit','judith','maccabees','romans','ezekiel','peter','esther','psal','galatians','apocalypse') and (re.match(r'[. ]*\d',r) or re.search(r'(?i)\b(?:of|book|books|st\.|s\.|saint|in|called|the prophet|1|2)$',l) and a not in ('kings','judges','numbers','acts','song','wisdom','mark') or re.search('(?i)book of$',l)):return upper(a)
  if a in ('chapter','part') and re.match(r' [IVXL]+\.',r):return upper(a)
  if a=='o' and w=='O':return w
  if a in ('tudes','nesses','ties','qual i','nesse','tude','ty','re','conning','cons','magni','quali','corruptibili','vertue','bee') and (loc in [('ch08',39),('ch04',32)] or w=='Bee' or a in ('nesses','tudes')):return w
  if l.endswith(('’','‘')) and i>1 and s[i-2].isalpha():return a
  if l.endswith('-') and a in ('uzzah','ilands'):return upper(a)
  return upper(a) if start else a
 return word.sub(edit,s)
