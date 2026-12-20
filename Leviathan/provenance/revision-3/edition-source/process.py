from refine import *
def patch(s,a,b):
 assert s.count(a)==1,(a,s[:30]);return s.replace(a,b)
def apply_syntax(s,ts,loc):
 changes=syntax(s,ts,loc)
 for i,m,b,r in reversed(changes):
  s=s[:i]+b+s[i+1:]
 return s
def integrate(s):
 def repl(m):
  v=m[1]
  if (len(v.split())<=8 and re.fullmatch(r'(?i)(?:as (?:I|we|he|they|it|was|is|hath|has|shall|may|will|before|aforesaid|above|appears|appeareth|formerly|already|indeed|also|for example|in other|the word)\b[^.,:;?!“”()]*|I (?:think|say|suppose|mean|believe|confess)|for example|that is|it seems|if I may so say|in my opinion|saith he|say they|saith he again|for the most part|for instance|as it were|no doubt|I confess|as I said before)',v)
   and not re.search(r'(?i)\b(?:if|that|which|who|for|as|than|and|or|of|but|when|then|in|by|though|unless)\s*$',s[:m.start()]) and not re.match(r' (?:and|or|but|nor|yet|that is)\b',s[m.end():],re.I)):
   return ', '+v[0].lower()+v[1:]+','
  return m[0]
 return re.sub(r'(?<=\w) ?\(([^()]{2,68}?)\)(?= [A-Za-z])',repl,s)
def typ(s):
 s=s.replace('Mark 13..26.', 'Mark 13:26.').replace('7.16.,','7:16,')
 s=re.sub(r'\b(Lib|Ch|Chap|chapt|ch|chap|cap|ver|verse|v|Epist|Exod|Greg|Genes|Chro|Coll|Jerem|Math|Mar|Lib|Can|Thessal)\.(?=\d)',r'\1. ',s,flags=re.I)
 s=re.sub(r',\((?=[A-Za-z])',', (',s)
 s=re.sub(r'&[cC]\s*\.?',lambda m:'etc.'+(' ' if m[0].endswith(' ') else ''),s)
 s=re.sub(r'\b([ie])\. ([eg])\.',r'\1.\2.',s)
 s=re.sub(r' +([,.:;?!])',r'\1',s)
 s=re.sub(r'\( +','(',s);s=re.sub(r' +\)',')',s)
 s=re.sub(r'\b((?:Gen|Exod|Lev|Levit|Deut|Judg|Sam|King[s]?|Chron|Isa|Ezek|Mat|Matt|Mark|Luke|Joh|John|Act|Acts|Rom|Cor|Heb|Eph|Tim|Pet|Gal|Rev|Jer|Dan|Psal|Tit|Thess|Jam|Phil|Col|Josh|Jude|Mal|Zach|Ephes)\.?)[ ]*(\d+)\. *(\d+)',r'\1 \2:\3',s)
 s=re.sub(r'(?<=\d)\.(?=\))','',s)
 s=re.sub(r'(?<=\d),(?=\d)',', ',s)
 s=re.sub(r'(?<=\w), \((?!\d|[A-Za-z.]+\.? \d)([^();:.?!]{1,70}),\) ',r' (\1), ',s)
 s=re.sub(r'(?<=\w) \(([^();:.?!]{2,55}),\) (?=\w)',r' (\1), ',s)
 s=re.sub(r'(?<=\w), \(([^()]{2,85})\), ',r' (\1), ',s)
 s=re.sub(r'(?<=[a-z]), (than )',r' \1',s)
 s=re.sub(r'\b(?i:me thinks)\b',lambda m:'Methinks' if m[0][0].isupper() else 'methinks',s)
 return s
def clauses(s,ts,restrictive=False):
 # Only remove the paired boundaries of a relative with an explicit restrictive reading.
 for i,n,p,t,d,h,_ in ts:
  if d=='relcl' and restrictive:
   m=re.search(r', ((?:which|that|who) [^,;:]{1,110}), (?=(?:are|were|have|must|can|shall)\b)',s,re.I)
   if m and m.start()<i<m.end():return s[:m.start()]+' '+m[1]+' '+s[m.end():]
 # An initial adverbial and its governing predicate must have distinct subjects.
 if s.startswith(('When ','If ','Though ','While ')):
  # A modern tagger can mistake the finite historical verb for a second noun.
  for j,(i,n,p,t,d,h,_) in enumerate(ts):
   if t=='VBN' and any(v[4]=='auxpass' and v[5]==j for v in ts[:j]) and not re.search(r'[,;:()]',s[:i]):
    if re.match(r' (?:the|a|an|his|their|this|that) [a-z]+ [a-z]+eth\b',s[i+n:],re.I):
     return s[:i+n]+','+s[i+n:]
   if d!='advcl' or h<=j or i>100:continue
   before,after=ts[:j],ts[j+1:h]
   if not any(dep.startswith('nsubj') and hd==j for _,_,_,_,dep,hd,_ in before):continue
   for z in range(j+1,h):
    if ts[z][4].startswith('nsubj') and ts[z][5]==h:
     left=z
     while left>j+1 and ts[left-1][4] in ('amod','det','poss','compound'):left-=1
     x=ts[left][0]
     if not re.search('[,;:()“”]',s[:x]) and left==j+1 and x>15:
      return s[:x].rstrip()+', '+s[x:]
 return s
def outline(x,copy=True):
 from copy import deepcopy
 if copy:x=deepcopy(x)
 for el in x.iter():
  if tag(el)=='li':
   raw=el.text or ''
   parts=raw.split(' ',1)
   if len(parts)==2:el.text=parts[0]+' '+upper(parts[1].lower().replace('quantity, and motion','quantity and motion').replace('the earth and stars','the earth and stars').replace('&c .','etc.').replace('special kinds, and','special kinds and').replace('figure, by number','figure, by number').replace('motion, and quantity','motion and quantity'))
  if tag(el)=='strong':
   el.text=upper(el.text.lower())
   el.tag='{http://www.w3.org/1999/xhtml}dfn'
 return text(x)
def run(s,loc):
 k,n=loc;x=nodes[loc];kind=tag(x)
 if kind=='blockquote':return s
 if x.get('class')=='taxonomy':return outline(x)
 if k=='title':return ['Leviathan','Or the matter, form, & power of a commonwealth ecclesiastical and civil',s,s][n-1]
 if k=='dedication' and n in (1,2,4,5,6):
  return {1:'To my most honour’d friend Mr. Francis Godolphin of Godolphin',2:'Honour’d sir.',4:s,5:s,6:s.replace('APRIL','April')}[n]
 t=apply_syntax(s,analysis[loc],loc)
 if t==s:t=clauses(s,analysis[loc])
 if loc in quotes:
  a,b,_=quotes[loc]
  if a not in t:print('overlap',loc);t=s
  t=patch(t,a,b)
 for a,b in typos.items():t=re.sub(r'\b'+a+r'\b',b,t)
 t=spelling(t,loc)
 t=integrate(t)
 t=typ(t)
 t=cap(t,loc,kind)
 t=local(finish(t,loc),loc)
 t=re.sub(r'([,;:])\)(?= [A-Za-z])',r')\1',t)
 t=re.sub(r'([,;:])\)(?=[,;:])',')',t)
 t=re.sub(r'\b([Ff]or|[Aa]nd|[Bb]ut|[Nn]or|[Yy]et) (this |that |the |his |her |their |our )?([a-z]+), (is|are|was|were|hath|have|must|may|shall|doth)\b',r'\1 \2\3 \4',t)
 t=re.sub(r'\b([Ii]n|[Bb]y|[Ff]or|[Oo]f) (this |that |the |a |an )?([a-z]+), (is understood|is meant|is signified)\b',r'\1 \2\3 \4',t)
 if loc==('ch01',6):
  t=t.replace('seeming or fancy, is','seeming or fancy is').replace('called sensible, are','called sensible are').replace('thing we see, is','thing we see is')
 if loc==('introduction',8):t=t.replace('erroneous doctrines, are','erroneous doctrines are')
 if loc==('dedication',3):t=t.replace('most offend, are','most offend are')
 t=t.replace('the commonwealth, is law','the commonwealth is law').replace('the laws of nature, is the true','the laws of nature is the true')
 if kind in ('h1','h2') and not re.search(r'(?i)(?:etc|viz|st|chap|ver|\d)\.$',t):t=t.rstrip('.')
 if kind=='h2':
  t=re.sub(r'(?<![,;:]) what$',', what',t)
  t=t.replace('Reason what it is','Reason, what it is').replace('Renouncing (or) transferring right what; obligation duty injustice','Renouncing or transferring right, what; obligation, duty, injustice')
 t=re.sub(r'(?<=[a-z])\((?=[a-zA-Z])',' (',t)
 t=t.replace(',etc.',', etc.').replace('13:26. and 14.26.', '13:26 and 14:26.')
 if loc[0]=='ch10':
  t=re.sub(r'(?i)(?<![a-z])(To [^.;:!?“”()]{2,135}), (is to (?:dis)?honour)\b',r'\1 \2',t)
  t=t.replace('at a low rate, is to dishonour','at a low rate is to dishonour').replace('value we set on one another, is','value we set on one another is')
 t=t.replace('a man, that after a little endeavour to quit his lusts, is vanquished','a man that, after a little endeavour to quit his lusts, is vanquished')
 t=t.replace('of all, that he that already is their sovereign, shall do','of all that he that already is their sovereign shall do')
 t=t.replace('of them, that holding this foundation Jesus is the Christ, shall','of them that, holding this foundation Jesus is the Christ, shall')
 if loc==('ch01',3):t=t.replace('and by diversity of working produceth','and, by diversity of working, produceth')
 if loc==('ch13',4):t=t.replace('of the mind, (setting aside','of the mind (setting aside').replace('as prudence), while','as prudence) while')
 if kind=='h1' and loc[0]=='ch10':t=t.replace('honour and worthiness','honour, and worthiness')
 return t
if __name__=='__main__':
 rs=[run(s,loc) for loc,s in blocks.items()]
 (tmp/'results.json').write_text(json.dumps(rs,ensure_ascii=False),encoding='utf8')
 print(len(rs),collections.Counter(c for c in '\n'.join(rs) if c in ',:;“”()'))
