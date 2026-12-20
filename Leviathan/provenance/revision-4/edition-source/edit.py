from flags import *
from collections import Counter,defaultdict
import gzip,unicodedata
from difflib import SequenceMatcher
def write(path,cols,items):
 with (out/path).open('w',encoding='utf8',newline='') as f:
  writer=csv.writer(f,delimiter='\t',lineterminator='\n')
  writer.writerow(cols.split());writer.writerows(items)
def lexical(t):return re.findall(r'\w+',t.lower())
with gzip.open(src/'analysis.json.gz','rt') as fh:parse={tuple(k):v for k,v in map(json.loads,fh)}
keep=set(map(int,'1 2 5 7 8 10 12 14 16 19 24 32 38 39 41 43 44 45 49 50 51 55 58 59 60 62 63 66 67 71 73 76 79 81 83 85 86 87 89 91 97 100 101 102 103 104 109 112 114 116 118 119 120 121 126 128 129 130 134 135 136 138 139 142 143 144 148 151 155 157 158 162 164 165 166 174 175 177 178 181 184 187 189 191 196 197 201 202 203 205 208 210 215 216 217 218 219 220 221 225 226 231 234 236 237 238 239 243 245 246 247 248 250 253 255 260 261 262 263 264 265 266 272 273 274 278 280 281 282 283 286 288 290 291 292 293 297 298 300 302 306 307 309 314 315 318 321 323 328 329 330 331 332 333 334 335 336 337 338 339 340 341 343 345 346 349 352 355 357 359 360 365 368 369 370 372 373 375 377 378 382 386 389 392 394 398 401 404 406 409 410 412 414 416 417 420 423 427 430 431 432 434 435 436 438 439 440 443 448 449 452 454 455 457 459 460 465 466 468 471 472 475 477 478 479 481 483 485 487 489 490 494 495 497 501 502 503 504 506 507 509 510 514 516 517 518 519 520 522 523 524 527 528 529 532 536 537 539 543 544 547 548 549 556 557 559 560 561 565 566 570 571 572 573 574 577 578 580 581 584 586 589 590 592 594 596 597 598 599 600 602 603 605 609 612 614 615 616 617 619 620 625 626 627 629 630 631 632 633 634 635 640 641 642 643 645 646 647 649 653 655 656 657 658 659 662 663 664 665 666 667 668 671 672 674 675 677 678 680 681 682 684 688 690 694 695 696 698 700 702 703 704 705 706 707 711 712 713 714 716 719 720 725 729 730 731 736 737 738 739 743 744 745 749 750 751 752 753 754 757 758 759 761 762 763 768 769 771 773 774 780 781 783 784 785 786 787 788 791 793 794 796 797 798 804 806 807 810 812 815 817 820 821 822 823 826 828 829 833 835 843 844 846 848 849 855 857 858 861 863 866 868 869 870 873 42 47 52 54 65 80 88 98 110 117 153 222 227 249 277 299 327 354 407 494 508 535 546 583 601 610 613 674 770 818'.split()))
plans=defaultdict(dict)
def add(loc,i,a,b,why):
 s=blocks[loc];assert s[i:i+len(a)]==a,(loc,a,s[i:i+20])
 if a!=b:plans[loc].setdefault(i,(a,b,why))
def literal(a,b,why,where=None):
 count=0
 for loc,s in blocks.items():
  if where and loc!=where:continue
  for m in re.finditer(re.escape(a),s):
   l=0
   while l<min(len(a),len(b)) and a[l]==b[l]:l+=1
   u,v=len(a),len(b)
   while min(u,v)>l and a[u-1]==b[v-1]:u-=1;v-=1
   add(loc,m.start()+l,a[l:u],b[l:v],why);count+=1
 if not count:print('unused',a)
for i,(loc,a) in hits.items():
 if i in keep:continue
 m=blocks[loc][a];assert m in ',;'
 add(loc,a,m,'','dependent cause' if m==';' else 'predicate cohesion')
for i in (15,461):
 loc,a=hits[i];add(loc,a-7,'',' ,'.strip(),'paired aside')
for i in [472,524,535,647,698,751,861]:
 loc,a=hits[i];s=blocks[loc];m=re.search(r'\b(?:which|that|who|Josiah) (?=(?:having|not hearkning|reading|being|hating))',s[max(0,a-65):a])
 if m:add(loc,max(0,a-65)+m.end()-1,'',',','paired participle')
# Context-specific substantives. Partitives, distributives and counted objects remain open.
closed={4,6,8,11,13,14,15,16,17,18,20,21,22,23,25,26,29,30,31,32,36,39,40,41,42,43,44,45,46,47,48,49,50,51,54,55,56,58,59,60,61,62,64,65,66,67,69,75,76,78,80,81,83,84,88,90,91,97,99,101}
pron=[]
for loc,s in blocks.items():
 for m in re.finditer(r'\b(?:every|any|some) (?:one|thing)\b(?! of)',s,re.I):
  if len(pron) in closed:add(loc,m.start(),m[0],m[0].replace(' ',''),'indefinite pronoun')
  pron.append((loc,m.start()))
assert len(pron)==102
orth=dict(canonizations='canonisations',canonization='canonisation',canonized='canonised',canonizing='canonising',evangelization='evangelisation',naturalized='naturalised',vigor='vigour',recompence='recompense',diversly='diversely',countrie='country',politick='politic',moveable='movable',immoveable='immovable',practise='practice',eve='Eve',frowardenesse='frowardness')
orth['self love']='self-love'
for loc,s in blocks.items():
 if loc==('ch09',6) or tag(nodes[loc])=='blockquote':continue
 for m in re.finditer(r'\b(?:'+'|'.join(orth)+r')\b',s,re.I):
  a=m[0];b=orth[a.lower()]
  if a=='practise' and s[:m.start()].endswith('to '):continue
  if a[0].isupper():b=b.capitalize()
  add(loc,m.start(),a,b,'proper name' if a.lower()=='eve' else 'house spelling')
for a,b in [('make pan the author','make Pan the author'),('the pythian oracle','the Pythian oracle'),('both of the old, and New Testament','both of the Old, and New Testament'),('Good evil','Good, evil'),('Delight displeasure','Delight, displeasure'),('Pleasure offence','Pleasure, offence'),('joy pain grief','joy, pain, grief'),('Pulchrum turpe; delightful profitable; unpleasant unprofitable','Pulchrum, turpe; delightful, profitable; unpleasant, unprofitable'),('valour fortitude','valour, fortitude'),('own revengefulness.','own, revengefulness.'),('the thing seen, sendeth','the thing seen sendeth'),('the thing heard, sendeth','the thing heard sendeth'),('which endeavour because outward,','which endeavour, because outward,'),('As, much experience','As much experience'),('so, is much science, sapience','so, is much science sapience'),('renouncing, and transferring','renouncing and transferring'),('that is that every one be','that is, that every one be'),('which is called appetite, and for the appearance of it delight, and pleasure','which is called appetite, and for the appearance of it delight and pleasure'),('seemeth to be, a','seemeth to be a'),('whether godly, or wicked','whether godly or wicked'),('No law, made after a fact done,','No law made after a fact done'),('such things as caused delight,','such things as caused delight'),('his own passions, and self-love','his own passions and self-love'),('the man, and the living body','the man and the living body'),('Christ, and the Holy Ghost','Christ and the Holy Ghost'),('that in sum, it','that in sum it'),('for, general, universal','for general, universal'),('that is the enemy)','that is, the enemy)')]:
 literal(a,b,'local reading')
# Candidate decisions use R3 positions only. Parser suggestions are restricted by sentence context.
def propose(loc,s,tokens):
 words=[s[i:i+n].lower() for i,n,*_ in tokens]
 children=defaultdict(list)
 for j,t in enumerate(tokens):children[t[5]].append(j)
 for j,(i,n,pos,tg,dep,h,ent) in enumerate(tokens):
  if words[j] not in (',',';',':') or j<1 or j+2>=len(tokens):continue
  m=words[j];w=words[j+1];p=words[j-1];q=words[j+2]
  if s[i+1:i+2]!=' ' or not w.isalpha() or i in plans[loc]:continue
  pre=re.split(r'[.?!;:“”()]',s[:i])[-1].lower()
  after=re.split(r'[.?!;:“”()]',s[i+2:])[0].lower()
  last=pre.split(',')[-1]
  def put(why,b=''):add(loc,i,m,b,why)
  if m==':' and w in ('and','but','for','yet','nor','whereas') and len(pre.split())>2:
   if w=='for' and len(pre.split())>=10 and len(after.split())>=5 and s[i+2]=='f' and '“' not in s[:i] and '”' not in s[:i]:
    add(loc,i,': f','. F','independent rationale')
   elif w in ('and','but','yet','nor') and q not in ('first','secondly','then','that','also') and not pre.endswith(('thus','as follows','this','words')):put('continuative colon',';')
  if m==';':
   if w=='yet' and re.search(r'\b(?:although|though|albeit)\b',pre) and pre.count(',')<=2:put('concession',',')
   if w=='so' and re.match(r'^(?:and |for )?as ',pre.strip()) and pre.count(',')<3:put('parallel clauses',',')
   if w=='that' and re.search(r'\b(?:infer|consequent|to say is this|there is this inconvenience|this inconvenience|it follows|evident|manifest|it followeth)$',last):put('following explanation',':' if p in ('this','inconvenience') else '')
   if w=='which' and q in ('is','was','are','were','must') and pre.count(',')<2 and not re.search(r'\b(which|whose|whom)\b',last):put('supplementary relative',',')
   if w in ('when','if','because','though','whereas') and pre.count(',')<=1 and len(pre.split())>=3 and not re.search(r'\b(?:either|first|secondly|or|if|though|when)\b',pre):put('subordination',',')
  if w=='that' and m==',' and q not in ('is','was','are','were','being','same','of','which','also','only') and re.search(r'\b(?:cometh to pass|comes to pass|followeth|follows|consider|considered|affirmeth|affirm|affirmed|think|thinketh|imagined|remember|remembereth|confess|confesseth|deny|denieth|denied|granted|grant|conclude|concluded|hath been shown|is evident|is manifest|is plain|it appears|it appeareth|is certain|is clear|am well satisfied|am satisfied|persuaded|believe|believeth|believed|suppose|supposeth|supposed|teacheth|taught|demonstrate|prove|proveth|proved|imply|implieth|perceive|perceiveth|to teach us|a confession|no doubt|doubt not|know|knoweth|knew|signifies|signifieth|signify|assureth|understand|understood|we see|we find|such a manner|in such sort)$',last):put('content clause')
  if w=='whether' and m==',' and re.search(r'\b(?:question is|question was|know|consider|ask|asked|judge|determine|doubt|doubtful|examine|inquire|enquire|see|discern)$',last):put('indirect question')
  if w=='to' and m==',' and tokens[j+2][3]=='VB' and re.search(r'\b(?:able|ought|bound|obliged|endeavour|endeavoureth|begin|began|desire|desireth|power|liberty|right|authority|promise|promised|commanded|forbidden|permitted|constrained|compelled|refuse|please|necessary|lawful|sufficient|fit|impossible|possible|willing|unwilling|oblige|useth|seemeth|seems|is said|said|required|inclined|resolved|intended|persuaded|obligeth him)$',last):put('infinitive')
  if w in ('from','in','of','by','on','upon') and m==',' and re.search(r'\b(?:proceedeth|proceeds|proceed|consisteth|consists|dependeth|depends|differeth|differs|ariseth|arise|arises|derived|consist|followeth|meant|grounded|founded)$',last):put('prepositional complement')
  if m==',' and w=='as' and re.search(r'\b(?:so (?:great|small|many|much|little|far|long|high|strong)(?: \w+){0,3}|as (?:much|many|well|great|little|far|long|soon|often|good|strong)|in such (?:manner|sort)|such (?:a |an )?\w+)$',last) and q not in ('if','it','for','also','when','in'):put('degree')
  if w in ('and','or','nor','but') and m in (',',';'):
   if q in ('which','where','though','when','that','therefore','if','because','then','yet','so','consequently','in','as','but','for','by','with','from','to','upon','of','without','at','not','also','other','all') or tokens[j+2][2] in ('PRON','CCONJ','SCONJ'):safe=False
   else:safe=True
   pair={'nor':'neither','or':'either','and':'both','but':'not only'}[w]
   if re.search(r'\b'+pair+r' (?:[\w’]+ ){0,5}[\w’]+$',last) and not re.search(r'\b(and|or|nor|but|which|who|that|is|was|hath|are|were|if|when)\b',last.split(pair+' ')[-1]) and (w!='but' or q=='also') and (safe or q in ('by','of','in','to','from','also','with','not')):put('paired conjunction');continue
   if m!=',' or w=='but' or not safe or tokens[j+1][4]!='cc':continue
   head=tokens[j+1][5]
   if head>=j or j-head>3 or head<1 or ',' in words[head:j] or any(words[c] in (',','and','or','nor') for c in children[head] if c<j) or (head and words[head-1] in (',','and','or','nor')):continue
   if re.search(r'\b(?:which|whose|whereas|who|because|when|though|if|as|where|unless)\b',last) and ',' in pre:continue
   if ',' in pre and len(last.split())<=3:continue
   for c in children[head]:
    if c<=j+1 or c>j+4 or tokens[c][4]!='conj' or tokens[c][2]!=tokens[head][2]:continue
    if any(tokens[z][4] in ('nsubj','nsubjpass','csubj','expl','mark','cc','conj') for z in children[c]):continue
    if c==j+2 and head==j-1 and tokens[c][2] in ('NOUN','ADJ','ADV','PROPN') and tokens[head][4] not in ('appos','conj') and (j+3>=len(words) or words[j+3] not in ('and','or','nor')):put('binary coordination')
    if tokens[c][2]=='VERB' and tokens[c][3]==tokens[head][3] and c==j+2 and tokens[c][3] in ('VB','VBZ','VBG','VBN','VBD','VBP') and len(last.split())>=2:put('shared predicate')
  if p=='therefore' and m==',' and re.search(r'^(?:and |but |he |they |we |i |it )?therefore$',pre.strip()) and q and w not in ('if','when','as','though','that','whether','for','in','by','where','to','with','without','upon','from','after','before','because','unless','seeing','having','being','whatsoever','whosoever'):put('integrated adverb')
for loc,s in blocks.items():
 if tag(nodes[loc]) not in ('section','blockquote'):propose(loc,s,parse[loc])
exec((src/'polish.py').read_text(encoding='utf8'))
def run(loc):
 s=blocks[loc];last=len(s)+1
 for i,(a,b,why) in sorted(plans[loc].items(),reverse=True):
  assert i+len(a)<=last,(loc,i,a,b,why,last)
  s=s[:i]+b+s[i+len(a):];last=i
 return s
new={loc:run(loc) for loc in blocks}
if __name__=='__main__':
 print(Counter(why for d in plans.values() for a,b,why in d.values()))
 for loc,d in plans.items():
  s=blocks[loc]
  for i,(a,b,why) in d.items():print(why,*loc,i,s[max(0,i-41):i]+'['+a+'>'+b+']'+s[i+len(a):i+len(a)+32])




