from corpus import *
import spacy, gzip
nlp=spacy.load('en_core_web_sm',exclude=['lemmatizer'])
def parse(items):
 # Preserve character offsets. Downcase noninitial words on a second reading to reduce false proper nouns.
 for d in nlp.pipe(items,batch_size=12):
  yield [[t.idx,t.text,t.pos_,t.tag_,t.dep_,t.head.i,t.ent_type_] for t in d]
if __name__=='__main__':
 items=list(blocks.values())
 low=[re.sub(r'(?<![.?!]\s)\b[A-Z][A-Za-z]+',lambda m:m[0] if m.start()==0 or m[0] in ('God','Christ','Jesus','Moses','Lord','St','Mr','Israel','Rome','England','David','Paul','John','Peter','Holy','Spirit','Ghost','Jews','Jew','Christian','Christians','Abraham','Latin','Greek') else m[0].lower(),s) for s in items]
 cache=src/'analysis.json.gz'
 with gzip.open(cache,'wt',encoding='utf8') as f:
  for loc,tokens in zip(blocks,parse(low),strict=True):
   assert all(blocks[loc][i:i+len(w)].lower()==w.lower() for i,w,*_ in tokens)
   f.write(json.dumps([loc,[[i,len(w),*other] for i,w,*other in tokens]],separators=(',',':'))+'\n')
 print(len(items),cache.stat().st_size)
