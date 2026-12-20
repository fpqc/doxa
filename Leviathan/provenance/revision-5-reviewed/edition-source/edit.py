from sweep import *
import unicodedata
def numbers(s):return set(map(int,s.split()))
commas=numbers('4 5 6 8 17 18 21 22 23 26 30 31 35 37 43 45 46 48 56 58 63 69 72 89 92 94 99 100 106 113 114 116 117 123 125 131 133 142 143 145 148 149 152 153 157 161 162 167 168 178 182 184 185 194 195 199 201 202 211 226 232 240 268 270 272 275 278 280 282 283 286 287 298 300 306 308 323 327 330 333 346 347 348 364 373 390 393 394 395 401 412 415 421 426 428 431 432 435 440 441 446 459 465 466 493 500 501 508 542 543 559 579 589 605 643 645 667 676 693 709 713 740 744 747 757 767 770 776 786 801 813 814 826 827 837 838 839 845 848 869 872 897 901 930 937 946 953 956 968 971 973 989 990 995 996 1020 1032 1034 1036 1048 1056 1061 1079 1082 1091 1092 1105 1107 1109 1141 1149 1151 1179 1182 1200 1215 1216 1220 1224 1234 1235 1242 1246 1254 1256 1257 1259 1260 1261 1276 1278 1291 1292 1303 1305 1307 84 107 130 132 160 166 207 235 277 299 325 329 345 377 434 738 784 900')
integrate=numbers('1 36 38 76 96 115 171 180 183 190 228 239 248 328 340 368 386 418 425 438 464 532 602 763 843 918 1031 1045 1049 1050 1057 1130 1204 1213')
dash=numbers('7 19 20 68 105 150 192 193 231 251 503 590 724 871 1174 1258 1286')
trim=numbers('34 139 156 229 247 437 568 655 749')
shift=numbers('256 363 660 780')
end=numbers('12 64 85 316 938')
blocked={('ch09',6),('ch38',13)}
decisions=defaultdict(list)
def stage(loc,i,j,t,kind):
 s=blocks[loc]
 if s[i:j]==t:return
 assert loc not in blocked and 0<=i<=j<=len(s)
 for a,b,old,new,why in decisions[loc]:
  if i==a and j==b and new==t:return
  assert j<=a or b<=i,(loc,s[i:j],old,t,new)
 decisions[loc].append((i,j,s[i:j],t,kind))
def scopes(s,a,b):
 l=a-1 if a and s[a-1]==' ' else a
 if l and s[l-1] in ',;:':l-=1
 r=b+1 if b<len(s) and s[b]==',' else b
 return l,r
def wrap(s,a,b,style):
 l,r=scopes(s,a,b);inside=s[a+1:b-1];suffix=s[r:r+1]
 if style=='comma':return l,r,', '+inside+(',' if suffix==' ' else '')
 if style=='plain':return l,b,' '+inside
 if style=='dash':return l,r,'—'+inside+'—'
 if style=='trim':return l,b,' ('+inside+')'
 if style=='shift':return l,r,' ('+inside+'),'
 if style=='end':
  assert inside.endswith('.')
  if inside.startswith('for motion'):return l,b,'. (For motion produceth nothing but motion.)'
  return l,b,' ('+inside[:-1]+').'
 raise ValueError(style)
parent=[]
for j,(loc,a,b) in enumerate(par,1):
 s=blocks[loc];inner=s[a+1:b-1]
 styles=[v for seq,v in [(commas,'comma'),(integrate,'plain'),(dash,'dash'),(trim,'trim'),(shift,'shift'),(end,'end')] if j in seq]
 if styles:
  style,=styles
  i,k,t=wrap(s,a,b,style)
  stage(loc,i,k,t,'aside '+style)
  reason={'comma':'Supplement or apposition','plain':'Integrated modifier','dash':'Interrupting explanation','trim':'Redundant outer boundary','shift':'Boundary belongs to host clause','end':'Host sentence closure'}[style]
 elif re.search(r'\d|chapter|^verse\b',inner,re.I):style='protect';reason='Reference or numbered material'
 elif loc in blocked or re.search(r'\b(not|unless|except|only|if|neither|without|never|no|whatsoever)\b',inner,re.I):style='protect';reason='Scope or structure'
 elif '“' in inner or '”' in inner or re.match('saith|he saith',inner):style='protect';reason='Quotation or attribution'
 elif len(inner.split())>9 or ',' in inner or ';' in inner:style='retain';reason='Extended or internally punctuated explanation'
 else:style='defer';reason='Preserve existing level of separation'
 parent.append((j,*loc,a,b,style,reason,s[max(0,a-34):b+34]))
weak=numbers('1 12 29 32 39 43 49 66 73 89 92 96 104 114 130 142 165 173 219 258 261 317 319 333 350 399 436 439 452 467 475 510')
divide=numbers('3 4 6 11 28 40 46 52 61 71 74 86 100 103 108 118 120 123 132 147 152 155 159 182 193 200 211 215 223 226 235 254 268 297 299 302 320 325 329 337 339 340 349 373 376 378 404 406 416 430 434 447 450 456 482 487 499 501 504 511 525 531 546')
prior=[]
for j,(loc,i,why) in enumerate(strong,1):
 s=blocks[loc];action='retain';context=s[max(0,i-62):i+74]
 if j in weak:
  assert s[i]==';';stage(loc,i,i+1,',','linked contrast or parallel continuation');action='comma'
 if j in divide and s[i]==';' and s[:i].count('(')==s[:i].count(')') and s[:i].count('“')==s[:i].count('”'):
  stage(loc,i,i+3,'. '+s[i+2].upper(),'argument boundary');action='new sentence'
 prior.append((j,*loc,i,why,action,context))
def change(loc,a,b,reason):
 s=blocks[loc];m=list(re.finditer(re.escape(a),s))
 assert len(m)==1,(loc,a,len(m))
 stage(loc,m[0].start(),m[0].end(),b,reason)
def allhits(expr,sub,reason):
 for loc,s in blocks.items():
  if loc in blocked:continue
  for m in re.finditer(expr,s):stage(loc,m.start(),m.end(),m.expand(sub),reason)
allhits(r'\b([Ii])n so much as\b',r'\1nsomuch as','compound')
allhits(r'\bone’s self\b','oneself','reflexive')
allhits(r'\bsetling\b','settling','spelling')
allhits(r'(?<=can derive )no thing\b','nothing','compound')
allhits(r'(?<=“)lot said','Lot said','proper name')
allhits(r'— (?=\w)','—','closed definition dash')
def finish():
 new={}
 for loc,s in blocks.items():
  for i,j,old,t,why in sorted(decisions[loc],reverse=True):
   assert s[i:j]==old,(loc,i,old,s[i:j])
   s=s[:i]+t+s[j:]
  new[loc]=s
 return new


# Boundaries linked to the same host clause are committed as one edit.
def candidate(s):
 for m in re.finditer(r'\b(which|who) ((?:having|being) [^;:.!?()“”]{1,76}?), (?=(?:is|was|are|were|had|have|hath|consist|retain|he|she|their|her|there|for every|a man|no act|the commonwealth|believe)\b)',s):
  yield m.start(),m.end(),m[1]+', '+m[2]+', ','participial pair'
 for m in re.finditer(r'\b(which|who) (in sum|as I have (?:said|formerly declared)|in my judgement) (?=is|are|was|were)',s):
  yield m.start(),m.end(),m[1]+', '+m[2]+', ','parenthetic pair'
 for m in re.finditer(r'\b(as I have (?:said|formerly declared|shown)(?: before)?|in my judgement|having (?:heard|examined) the \w+)(,?) (?=(?:is|was|were|are|pronounced|hath|must|can)\b)',s):
  if m.start()>2 and s[m.start()-2]!=',' and m[2]:yield m.start()-1,m.end(),', '+m[1]+', ','supplement'
  elif m.start()>2 and s[m.start()-2]==',' and not m[2]:yield m.start(),m.end(),m[1]+', ','supplement'
 for m in re.finditer(r'\b(?:saith|saying|said|speaks|in these words|in express words|say thus|was thus|again|Again|Secondly|psalmist|of Genesis|his politics|of our Saviour|St\. Peter|St\. Paul|by a certain ruler|where he saith|Christian faith in general|in the like place|in aeternum|unto Jerusalem|by a voice|place|a synagogue of the Jews|second coming of Christ|himself)([,;]) (\([^()]{1,49}\)) (?=“)',s):
  if re.search(r'\d',m[2]):yield m.start(1),m.end(),' '+m[2]+(': ' if m[1]==';' else ', '),'citation and speech'
 for m in re.finditer(r' (?:\((?:as (?:I have (?:formerly declared|said)))\))(?:,)? ',s):
  yield m.start(),m.end(),', '+m[0].split('(')[1].split(')')[0]+', ','supplement'
 for pat,rep,why in [
  (r'(\w+), (\(as he had previously declared\)), and ',r'\1 \2 and ','host coordination'),
  (r'(\bproceedeth) \((from the [^,.;()]+)\)',r'\1 \2','essential complement'),
  (r'(\bno other \w+); than ',r'\1 than ','comparison'),
  (r'\b(Though [^;:.?!]{2,75}); yet ',r'\1, yet ','concessive pair'),
  (r'(\b(?:matter is \w+|from the diversity of \w+|rejected the \w+)); because ',r'\1 because ','cause'),
  (r'(\b\w+ was \w+): for (the \w+ (?:were|was) \w+\.)',r'\1; for \2','independent reason'),
  (r'(The \w+ of this \w+), proceedeth',r'\1 proceedeth','subject and verb'),
  (r'And therefore, he that would ',r'And therefore he that would ','adverb'),
  (r'(examine), (not only [^,;:.]+); (but also the \w+), (wherein \w+ \w+ \w+\.)',r'\1 \2 \3 \4','correlative and restriction')]:
  for m in re.finditer(pat,s):yield m.start(),m.end(),m.expand(rep),why
for loc,s in blocks.items():
 if loc in blocked:continue
 for a,b,v,w in candidate(s):
  if w=='participial pair' and loc in [('ch18',22),('ch23',16),('ch26',25),('ch26',71),('ch27',22),('ch30',47)]:continue
  if not any(a<j and i<b for i,j,*_ in decisions[loc]):stage(loc,a,b,v,w)
 for m in re.finditer(r'; (?=(as when|namely|that is(?: to say)?|though|because)\b)',s):
  k,n=loc;phrase=m[1]
  if phrase=='namely':mark=':' if (k,n) in [('ch08',39),('ch31',14),('ch39',11),('ch42',90),('ch42',128),('ch42',139),('ch44',27),('ch47',6),('review',7)] else ','
  elif phrase=='as when':mark=':' if k in ('ch02','ch09','ch17','ch21','ch23','ch27','ch34','ch36','ch46') else ','
  elif phrase=='though' and k=='ch30':mark=','
  elif phrase=='because' and k=='ch35':mark=','
  elif phrase.startswith('that is') and k in ('ch15','ch26','ch34','ch40','ch42','ch44','ch45','ch46'):mark=','
  else:continue
  stage(loc,m.start(),m.end(),mark+' ','illustration or explanatory continuation')
for a,b,why in [
 ('and it his duty','and it his duty','deferred'),
 ('having many heads, for every one','having many heads, for every one','deferred'),
 ('which being oftentimes but a conjunction of ignorance and passion is','which, being oftentimes but a conjunction of ignorance and passion, is','participial pair'),
 ('which together with the fever, was cured, by','which, together with the fever, was cured by','paired adjunct'),
 ('have been observed, before','have been observed before','adverb'),
 ('which kind of folly, I know','which kind of folly I know','object and predicate'),
 ('and if he were never so fit; yet','and if he were never so fit, yet','concession'),
 ('the difficulty of resolving it, ariseth','the difficulty of resolving it ariseth','subject and verb'),
 ('it cannot thence be inferred, that','it cannot thence be inferred that','content clause'),
 ('we find not, that ever','we find not that ever','content clause'),
 ('the question is no more, whether','the question is no more whether','content clause'),
 ('I am not sure, that generally','I am not sure that generally','content clause'),
 ('the names of perseus and Andromeda','the names of Perseus and Andromeda','proper name'),
 ('the gordian knot','the Gordian knot','proper name'),
 ('a far off','afar off','compound'),
 ('priviledge','privilege','spelling'),
 ('a priviledge','a privilege','spelling'),
 ('the title, by','the title by','preposition')]:
 if a!=b and a not in ('a priviledge','the title, by','and if he were never so fit; yet','the question is no more, whether'):allhits(r'\b'+re.escape(a)+r'\b',b,why)
exec((src/'reading.py').read_text(encoding='utf8'))
exec((src/'close.py').read_text(encoding='utf8'))
new=finish()
if __name__=='__main__':
 for loc,s in new.items():
  for i,j,x,y,w in sorted(decisions[loc]):
   if w not in ['aside comma','aside plain','argument boundary','closed definition dash','linked contrast or parallel continuation']:print(w,*loc,x,'=>',y)





