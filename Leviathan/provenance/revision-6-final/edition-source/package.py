from pathlib import Path
from zipfile import ZipFile,ZIP_DEFLATED
import hashlib,csv,json
out=Path('..')
def sha(p):return hashlib.sha256(p.read_bytes()).hexdigest()
notes=list(csv.reader((out/'notes.tsv').open(encoding='utf8'),delimiter='\t'))
for name in ['final-pass','review-for-model']:
 p=out/(name+'.txt')
 s=p.read_text('utf8').split('\nMARGINAL REFERENCES')[0].rstrip()
 p.write_text(s+'\n\nMARGINAL REFERENCES — linked destinations in reading order, numbered separately in each chapter. Leaf numbers count PDF pages from one.\n'+''.join(json.dumps(row,ensure_ascii=False)+'\n' for row in notes),'utf8')
(out/'README.md').write_text("""# Leviathan · R6 Final

This pass considers all 790 unique IDs from the R6 residual screen. It supersedes the open queue for those IDs. The earlier EPUB and audit remain unchanged.

## Reviewer files

Use Leviathan-r6-final.epub and final-pass.txt for the differences since R6 Reviewed. For a reviewer starting from R5 Reviewed use review-for-model.txt. Both include the note destinations so that changes in placement can be distinguished from lost text. The JSON arrays preserve exact strings and offsets in each canonical block. The two text files differ in baseline. word-diff.tsv goes back to Gutenberg.

## Decisions

| Disposition | Rows |
|---|---:|
| Retained after review | 502 |
| Layout or alignment difference | 72 |
| Already resolved in R6 | 6 |
| Linked to the preceding correction | 1 |
| Restored readings | 72 |
| Explicit editorial emendation | 1 |
| Greek restored | 52 |
| Marginal footnotes | 70 |
| Style and reference formatting | 10 |
| Open, with existing text retained | 4 |

The 205 edit operations produce 250 word-level groups in 136 blocks. For example, the Latin pair in Chapter XXXVIII now reads Infernus and Inferi. In Chapter XLII the order of “that is it which” is restored once across two alignment rows. One judgement goes beyond the Head. In Chapter XV, “so long as a man” follows Molesworth. The Head and Oxford have “so long a man” and Gutenberg has “so long as man”. This intervention is identified in the book and ledger.

The log includes 257 rows with image checks. Other decisions use the electronic witnesses and local context. The number in the leaf column counts the Smithsonian PDF from one, including its covers. Electronic comparison fields are alignment fragments. They can cross a heading and may exclude text set in a margin. Text fields for unchanged entries show the local pre-pass reading. For changes they record the actual replacement span, which can include nearby punctuation. Use replay-final.tsv in file order on the previous R6 blocks and in reverse order to undo changes. notes.tsv records the corresponding note contents.

## Margins and languages

The Head printing guides placement. Topical summaries remain navigable headings. In the reviewed passages, verified marginal references are linked footnotes at chapter ends with return links. This includes the Chapter XIII pointer restored in XVII. References printed in running prose remain in it. Chapter XX preserves the order of the printed Colossians citations and records Molesworth’s different order. The reference to verse 19 follows the printed errata. This pass is scoped to the queue and does not relocate every citation in the book.

Greek readings expand ligatures and use editorial accents. Three transliterations in Chapter XLV and the phrase “is it implieth” in the Review remain open. See open.tsv. No modern comparison edition was consulted. The textual witnesses are the existing project sources, the Smithsonian Head scan, the Oxford tradition and Molesworth, as recorded in the earlier R6 provenance report.

## Verification

EPUBCheck 5.2.1 returned zero errors and warnings. The package audit reconstructed all 2,082 canonical units, checked all 890 anchors, preserved the prior IDs and verified reversible diffs. All 70 note texts, targets and backlinks passed. Edge 159 opened the 57 XHTML files at widths of 320, 390 and 960 pixels and followed a Chapter XX footnote and its return link at each width. No horizontal overflow was found. Native reader popup behaviour and device pagination were not tested.

## Reproduction

The archive is relative to revision-6-final in the untracked Leviathan tree. Keep the earlier project directories in place. From edition-source run python -B decisions.py, build.py, audit.py and verify.py in that order, then package.py. Frozen fast.json contains the R6 alignment positions. To recalculate them use locate.py then fast.py with the local R6 witnesses and RapidFuzz. The original emendations and modernization ledgers describe the previous stages only. The latest layer is replay-final.tsv. The archive excludes historical scans and temporary proof images.
""",'utf8')
(out/'checksums.txt').write_text(''.join(sha(p)+'  '+p.name+'\n' for p in sorted(out.iterdir()) if p.is_file() and p.suffix in ['.epub','.md','.tsv','.txt'] and p.name!='checksums.txt'),'utf8')
with ZipFile(out/'R6-final-audit.zip','w',ZIP_DEFLATED) as z:
 for p in out.iterdir():
  if p.is_file() and p.suffix!='.zip':z.write(p,p.name)
 for p in Path('.').iterdir():
  if p.is_file() and p.suffix in ['.py','.txt','.log','.json','.css','.cjs'] and p.name not in ('patch.py','contexts.json','context.py'):z.write(p,'edition-source/'+p.name)
with ZipFile(out/'R6-final-audit.zip') as z:assert z.testzip() is None
print(sha(out/'Leviathan-r6-final.epub'))

