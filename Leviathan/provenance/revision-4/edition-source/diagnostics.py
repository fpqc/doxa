from edit import *
cats={
'P-SUBJ':r'\w+, (?:is|are|was|were|hath|doth|may|must|can)\b',
'P-COORD':r', (?:and|or|nor)\b',
'P-COMP':r', (?:that|whether)\b',
'P-COMPARE':r', (?:than|as)\b',
'P-INF':r', to \w+',
'P-SEMIDEP':r'; (?:that|which|who|whose|if|unless|because|when|where|as|though|although|whereas|whether)\b',
'P-COLON':r': (?:and|but|for|or|nor|yet|so)\b',
'P-REFORM':r'\b(?:that is(?: to say)?|in sum|for example|namely)\b',
'P-CORREL':r'\b(?:both|either|neither|not only) [\w ’]+[,;] (?:and|or|nor|but)\b',
'P-REL':r', (?:which|who|whom|whose)\b',
'P-PART':r', (?:being|having|\w+ing)\b',
'P-ADV':r'\btherefore,',
'P-BOUND':r': for\b',
'pronoun':r'\b(?:every|some|any) (?:one|thing)\b',
'historic':r'\b(?:compleasance|ministery|oftner|wandring|threatning\w*|fiftly|sixtly|romants|substract\w*|hearkning|weakning|throughly)\b',
'variants':r'\b(?:vigou?r|practi[sc]e|licen[cs]e|canon[is]+[sz]\w+|recompen[cs]e|divers[e]?ly|evangeli[sz]ation|naturali[sz]ed|honou?r|favo[u]?r|labo[u]?r|defen[sc]e|offen[sc]e|judg[e]?ment)\b',
'anomaly':r'\b(?:as my be|transferring or right|entended|depession|exorted|other then preachers|the other in animal motion|is such manner|and it his duty)\b'}
rows=[];report=[]
retained={(k,int(n),c.split('⟦')[0][-25:]) for _,k,n,st,_,c in readrows(out/'r3-flags.tsv') if st=='Retained'}
for cat,p in cats.items():
 counts=Counter()
 for loc,s in blocks.items():
  for m in re.finditer(p,s,re.I):
   v=next((why for i,(a,b,why) in plans[loc].items() if m.start()<=i<m.end() and (a or m.start()<i)),None)
   if not v and cat=='P-REFORM' and m.end() in plans[loc]:v=plans[loc][m.end()][2]
   if v:st='Modernized'
   elif cat=='P-SUBJ' and (loc[0],loc[1],s[:s.index(',',m.start())][-25:]) in retained:st='Retained';v='See R3 flag decisions'
   elif loc==('ch09',6) or cat=='historic':st='Protected';v='Source form or classification'
   elif cat=='pronoun':st='Retained';v='Distributive, count, contrast or distinct thing'
   elif cat=='variants':st='Retained';v='House spelling or context-specific grammatical form'
   elif cat=='P-REFORM' and s[m.end():m.end()+1]==',':st='Retained';v='Already delimited'
   elif cat=='P-REFORM' and re.search(r'\b(?:he|him|thing|all|which|one|man) $',s[:m.start()],re.I):st='False positive';v='Relative subject and verb'
   else:st='Deferred';v='Screen hit only. No further intervention without scope review.'
   counts[st]+=1
   rows.append((cat,*loc,m.start(),m[0],st,v,s[max(0,m.start()-30):m.end()+30]))
 report.append((cat,sum(counts.values()),sum(len(re.findall(p,t,re.I)) for t in new.values()),*(counts[k] for k in ('Modernized','Retained','Deferred','Protected','False positive'))))
write('diagnostics.tsv','screen R3 R4 Modernized Retained Deferred Protected False_positive',report)
write('screening.tsv','screen section block offset match status note R3_context',rows)
write('variants.tsv','spelling R3 R4',[(w,c,Counter(re.findall(cats['variants'],' '.join(new.values()).lower()))[w]) for w,c in [(w,Counter(re.findall(cats['variants'],S.lower()))[w]) for w in sorted(set(re.findall(cats['variants'],(S+' '+' '.join(new.values())).lower())))]])
for r in report:print(*r)


