import csv,json,pathlib
p=pathlib.Path(__file__).resolve().parent.parent
with (p/'revision-diff.tsv').open(encoding='utf8',newline='') as src,(p/'review-for-model.txt').open('w',encoding='utf8') as f:
 f.write('Leviathan | R3 to R4 | UTF-8 JSON arrays, one change per record. Offsets count Unicode characters from zero in a block. The marked context is R3. Empty strings and spaces differ. CORR marks the two proposed source repairs.\n')
 for row in csv.reader(src,delimiter='\t'):f.write(json.dumps(row,ensure_ascii=False)+'\n')
with (p/'review-for-model.txt').open(encoding='utf8') as f:
 next(f);rows=list(map(json.loads,f))
with (p/'revision-diff.tsv').open(encoding='utf8',newline='') as f:assert rows==list(csv.reader(f,delimiter='\t'))
print(len(rows)-1)
