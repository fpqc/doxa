import csv,json,pathlib
p=pathlib.Path(__file__).resolve().parent.parent
with (p/'revision-diff.tsv').open(encoding='utf8',newline='') as src,(p/'review-for-model.txt').open('w',encoding='utf8') as f:
 f.write('Leviathan | R4 to R5 | UTF-8 JSON arrays, one change per record. Offsets count Unicode characters from zero in a block. The marked context is R4. Empty strings and spaces differ.\n')
 for row in csv.reader(src,delimiter='\t'):f.write(json.dumps(row,ensure_ascii=False)+'\n')
with (p/'review-for-model.txt').open(encoding='utf8') as f:
 next(f);rows=list(map(json.loads,f))
with (p/'revision-diff.tsv').open(encoding='utf8',newline='') as f:assert rows==list(csv.reader(f,delimiter='\t'))
print(len(rows)-1)

import json,csv
with (p/'review-diff.tsv').open(encoding='utf8',newline='') as f,(p/'final-pass.txt').open('w',encoding='utf8') as dest:
 dest.write('Leviathan | Original R5 to reviewed R5 | Zero-based Unicode offsets in each block. Context comes from original R5. Preserve whitespace.\n')
 for row in csv.reader(f,delimiter='\t'):dest.write(json.dumps(row,ensure_ascii=False)+'\n')
