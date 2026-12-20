from review import *
groups=[
('Retain','Modern spelling or inflectional spelling is intentional'),
('Layout','Passion labels function as marginal definitions. The comparison separated labels from body text'),
('Layout','R6 separates the marginal summary from its argument. No prose is missing'),
('Retain','Keep the unaccented Latin spelling. The historical accent signals a grammatical form'),
('Retain','Preserve the project’s distinction between daemons and ordinary English terms'),
('Layout','Dedication signature and date are ordered differently. The signature remains present'),
('Layout','Marginal label in the comparison. Retain its structural position'),
('Retain','Keep etc. and the existing prose enumeration without duplicating numerals'),
('Already resolved','The R6 spelling or abbreviation already addresses this flag'),
('Retain','Do not import Molesworth’s grammatical or lexical modernisation'),
('Retain','Isolated electronic difference. R6 has the contextually supported form'),
('Retain','Arabic and Roman numbering or display of ordinals differs. No value change needed'),
('Retain','Keep the verb spelling with s and preserve its inflection'),
('Retain','No additional citation warranted at this position'),
('Retain','The comparison requires than. Earlier spelling then is not temporal here'),
('Retain','Mythological beings in this list are fauns')]
for row,reason in zip(lines('retain'),groups,strict=True):
 for i in map(int,row.split()):answers.setdefault(i,reason)
def record(ids,why,kind='Retain'):
 for i in map(int,ids.split()):
  assert i in Q,i
  if i not in ops:answers[i]=kind,why
record('10204','Transposition implemented once under 10203. Do not add a second verb','Linked')
record('104 106','The complete dedication includes Hobbes’s name and date. Oxford reverses their sequence','Layout')
record('851 1771 2478 2657 2942 3592 3822 5150 6445 7341 7349 7414 7434 7798 8505 8861 9024 9364 9662 9822 10311 12378 12978 13038 13594','The Head image supports R6 against a differing electronic or editorial reading')
record('2344','Deified closes the construction already in progress. The Head supplies no extra verb')
record('1671','Preserve privy counsellor for a person giving counsel')
record('2158','Public service in counsel is grammatical. The print has counsell')
record('11227','Our Saviour gives advice. There is no assembly in this passage')
record('4071','Actual modifies the verbal noun accusing in the Head')
record('7277','The Head confirms the elided participle')
record('8450','The Head glosses incantation with virtue of words, without a second by')
record('9920','The Head has before that Christian religion. Retain the conjunction')
record('13537','The Head also prints is it implieth. Molesworth’s in itself is a conjectural repair. Leave the crux visible','Open')
record('12538','The type does not settle the Greek spelling of latris securely. Preserve the transliteration','Open')
record('12806 12807','Uncertain accents and vowel representation in the paired torch terms. Preserve both transliterations','Open')
record('3886','Already represented by the marginal reference at 3884. No duplicate','Layout')
record('10357','The John reference is already represented at 10358','Layout')
record('8665 12422 12495','Additional source locator in Molesworth is not visible beside these words in the Head')
record('8574 9176 13560 13583 13644','The scan places the reference in the running text. Keep the numerical value and location')
record('12373','The scan confirms the verb. No extra in-text reference at this point')
record('991','Modern a before the consonantal onset of universal')
record('862 1875 3330 3407 4563 5852 6558 6729 8150 8392 8770 9110 9210 9211 9479 9884 10009 10141 10928 12456 12665','Gutenberg and Oxford agree on the construction. Molesworth alone is not sufficient reason to rewrite it')
record('1448','Have least pity fits the comparison with least obnoxious. Oxford agrees')
record('1101','Stupidity fits the antithesis with gravity. Oxford’s electronic spelling is anomalous')
record('3304','Form the wills expresses shaping them. Perform changes the sense')
record('3391 1155 2855','Retain modern spelling, including modern distribution of i and j where relevant')
record('3790 4585','Opening article retained. The Oxford extraction loses initial letters elsewhere')
record('1505','Keep the noun for advice')
record('13715','Retain the traditional closing formula present in Gutenberg and Molesworth')
record('13099','Keep pouring in the figurative description. Powering would suggest a different action')
record('8616','Keep the historical verb ending and the sense of perceiving water')
record('12203','The sense is removal by fire. Keep singed off')
record('4112','Practice is a noun here')
record('7269','Preserve the contraction')
record('11390 290 6235 11146 11359 9666 12851 12865','Keep the conventional spelling of the name')
record('11100 11101 11102 11109 9704 9705','Modern spelling of the theological term is intentional')
record('11218 12573 12930','Keep the ph spelling shared with phantasm')
record('10511 10764','Keep the expanded house abbreviation St.')
record('11983 11986 11999','Keep British spelling of exorcise and its participles')
record('5496 5923 12874','Do not regularise the Latin from a conflicting electronic form')
record('8024 8079 11341','Retain the established spelling without changing the inflection')
record('7193','Preserve the current participial spelling. Interessed is a historical variant')
record('10030 7944 13423','Keep the existing ecclesiastical term. The alternative form is not decisive')
record('1838 2460 4309 5350 6534 9535 10811 13679','Retain the normalised English spelling')
record('13455','Keep the existing plural and the wording shared with Oxford')
record('8978','No extra article. The preceding phrase already contains a')
record('13057','Recover the Latin pair')

record('865 1287 1592','The term is part of the running explanation. Do not remove it on the basis of an extraction gap')
record('10213','The comparison crosses a summary. Of opens the next paragraph and introduces its topic')
record('12258','Keep the longer adverb supported by Gutenberg and Molesworth')
record('3884 3886','Already represented by the marginal reference at 3884. No duplicate','Layout')
rows=[]
for i,x in Q.items():
 l,j,e,b,a,c,page,o,mo=F[i]
 if i not in answers:
  assert x[1] in ('Molesworth supports R5','Oxford supports Gutenberg'),x
  answers[i]=('Retain','The spelling and word division in “'+x[4]+'” are appropriate here. Keep the historical grammar')
 action,reason=answers[i]
 if i in ops:l,p,u,v=ops[i]
 else:p,u,v=j,b,b
 if i==10204:v='see 10203'
 if i==13537:reason='The Head also prints is it implyeth them all. Molesworth’s in itself is a conjectural repair. Leave the crux visible'
 if i==3104:reason+=' (editorial choice, not a diplomatic reading)'
 rows.append([i,*l,action,u,v,notes.get(i,('','',''))[2],reason,page if i in checked else '',x[5],x[6],a+'⟦'+b+'⟧'+c])
assert len(rows)==len(answers)==790
write('decisions-790.tsv','ID section block disposition R6_text final_text footnote reason Head_PDF_leaf Oxford_tokens Molesworth_tokens R6_context',rows)
write('open.tsv','ID section block disposition R6_text final_text footnote reason Head_PDF_leaf Oxford_tokens Molesworth_tokens R6_context',[r for r in rows if r[3]=='Open'])
write('replay-final.tsv','ID section block R6_offset before after',[[i,*l,p,u,v] for i,(l,p,u,v) in sorted(ops.items(),key=lambda z:z[1][1],reverse=True)])
d=R6.copy()
for backwards in (False,True):
 edits=readrows(out/'replay-final.tsv')
 for i,k,n,p,u,v in edits[::-1] if backwards else edits:
  l=k,int(n);s=d[l];j=int(p)
  if backwards:u,v=v,u
  assert s[j:j+len(u)]==u
  d[l]=s[:j]+v+s[j+len(u):]
 assert d==(R6 if backwards else B)
print(Counter(r[3] for r in rows),len(checked),len(set(r[8] for r in rows if r[8])))

