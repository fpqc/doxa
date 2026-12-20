from corpus import *
import spacy, gzip
nlp=spacy.load('en_core_web_sm',exclude=['lemmatizer'])
def parse(items):
 for d in nlp.pipe(items,batch_size=12):
  yield [[t.idx,t.text,t.pos_,t.tag_,t.dep_,t.head.i,t.ent_type_] for t in d]
if __name__=='__main__':
 items=list(blocks.values())
 cache=src/'analysis.json.gz'
 with gzip.open(cache,'wt',encoding='utf8') as f:
  for loc,tokens in zip(blocks,parse(items),strict=True):
   assert all(blocks[loc][i:i+len(w)].lower()==w.lower() for i,w,*_ in tokens)
   f.write(json.dumps([loc,[[i,len(w),*other] for i,w,*other in tokens]],separators=(',',':'))+'\n')
 print(len(items),cache.stat().st_size)
