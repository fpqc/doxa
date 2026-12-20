import csv,collections
r=list(csv.reader(open('../collation.tsv',encoding='utf8'),delimiter='\t'))[1:]
for t in ['both','mixed','ox','mo']:
 a=[x for x in r if x[5]==t]
 print(t,collections.Counter((x[7].lower(),x[8].lower()) for x in a).most_common(12))
for x in r:
 if max(len(t.split()) for t in x[6:10])>8:print(*x[:4],*[t[:48]+' '+str(len(t.split())) for t in x[6:10]])
