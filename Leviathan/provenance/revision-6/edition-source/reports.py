from pathlib import Path
from zipfile import ZipFile,ZIP_DEFLATED
out=Path('..')
def report(name,text):(out/(name+'.md')).write_text(text.strip()+'\n','utf8')
report('README',"""# Thomas Hobbes · Leviathan · R6 Reviewed

Start with Leviathan-r6-reviewed.epub. For a second reading give the reviewer the R5 Reviewed and R6 Reviewed EPUBs and review-for-model.txt. Add emendations.tsv for the textual rationale and unresolved.md for limitations. The full Gutenberg comparison is word-diff.tsv.

## Contents

- R6A.md and emendations.tsv cover textual restoration. The intermediate R6A text is preserved as ordered section, block, text triples in edition-source/r6a.json in the audit package.
- R6B.md, modernization.tsv and house-style.md cover modernisation and structure.
- validation.md records checks and limits. provenance.md identifies sources and isolation. fingerprints.tsv records SHA-256 values.
- coverage.tsv reports token counts. collation.tsv preserves all four readings for aligned differences. classification.tsv supplies normalised keys. residual-screen.tsv is a conservative filter for further work.
- revision-diff.tsv and review-for-model.txt give the same 475 word-level groups. Character offsets are zero-based Unicode code points in the specified block, with generated quotation marks counted. Use the stage logs in file order on the evolving text and in reverse order to undo. Fields may contain significant spaces. Read as UTF-8 TSV with standard CSV quoting.

## Rebuild

Keep the untracked Leviathan project tree, including Gutenberg, R2 through R4, R2 replay.tsv and revision-5-reviewed. The audit archive is relative to revision-6. In edition-source run python build.py then python audit.py with Python 3. The build uses frozen prepared.json and readings.txt. For fresh collation run download.py, extract.py, pages.py, align.py, prepare.py and register.py with the frozen witnesses matched against fingerprints.tsv. Use requests, beautifulsoup4, rapidfuzz and pypdfium2 as required. Run pages.py with PDFium and proof.py with PDFium and Pillow. render.cjs uses local Windows Edge and Playwright paths. The archive excludes source scans, third-party EPUBs and temporary captures. The original witnesses and earlier editions stay in the workspace.
""")
report('R6A',"""# R6A · Restoring the text

The most consequential defects are omissions between repeated phrases. Agreement with Gutenberg alone would have let them through.

| Location | Evidence and decision |
|---|---|
| III, b20 | Head PDF leaf 23 and Oxford scan 55 supply the missing sequence from magnitude through power and the sentence explaining infinity. The Molesworth electronic text also skips it. |
| X, b43 and b51 | Recover the contrasts between dominion and servitude and between large and small ambitions. The page images establish paragraph breaks. |
| XV, b64 | Leaf 95 restores the condition that others will observe the laws towards him. It limits the inference concerning a man who fails to observe them himself. |
| XXI, b10 | Restore the causal chain, the verb in the parenthesis and the subject of the resumed clause. |
| XXXI, b22 | Leaf 205 and Oxford scan 311 preserve the deliberate repetition linking worship, honour and recognition. |
| XXXV, b8 | Three alignment fragments belong to a single lost statement of the reciprocal terms of Abraham’s covenant. |
| XLII, b103 | Leaf 308 restores the distinction between accepting offerings and exacting payment. |
| XLV, b25 | Leaf 372 places the qualification about slave and voluntary servant only once. Remove its premature copy. |
| Review, b11 | Restore the distinction between laws and the officers who execute them. |

There are 338 logged operations, including 92 omission entries, 226 other readings, eight citation operations, seven deletions, three Greek restorations and two linked boundary moves. These count operations, not independent errors. An omission may be a single article. One restoration may occupy several rows. The text gained a net 594 word tokens from R5 to R6 under the audit tokenizer. The figure includes word division and changes to transcriptions.

## Coverage and method

The baseline reconstruction checks Gutenberg’s authorial prose against the original EPUB after collapsing whitespace. The project title is handled separately. All 2,082 R5 units went through comparison, including the dedication, introduction, four parts, 47 chapters and concluding review. Oxford and Molesworth each supply 50 corresponding prose streams. Chapter titles, part titles, summaries and other front matter were screened separately or in pooled heading and margin streams. A printed contents list is represented by live navigation. The first printing’s errata list is evidence, not a new chapter. The nineteenth-century apparatus and Oxford essay are outside Hobbes’s text.

Token alignment uses Gutenberg as pivot. Case folding, Unicode compatibility normalisation, ligature expansion, apostrophe handling and punctuation removal precede minimum-edit alignment. Intersecting and adjacent differences are grouped. Joining tokens for classification suppresses many hyphen and word-boundary effects. Exact punctuation is available in the witnesses and project ledgers. The headings have different sequences, and references can move between margins and prose. Classification labels describe alignments, not final editorial verdicts. Chapter IX’s diagram was checked separately against Smithsonian PDF leaf 55. Its repeated Philosophia prima serves as both explanation and branch label.

The independent screen found 13,715 groups. The broadest classes are 10,272 parallel pairs and 1,546 R5 readings matching Oxford after normalisation. The stage log takes precedence over the screen. A numeric operation ID points to the collation ID. Local operations carry evidence in their own rows. Of the operations, 74 cite an image directly. Others rely primarily on agreement between the two historical electronic witnesses and context. Head page numbers in the log count PDF leaves from one, including endpapers.

Inherited means present in the Gutenberg baseline, without attributing fault to a particular transcriber. A judgement about an ambiguous spelling can belong to the project. No claim of line-by-line verification against print is made. See unresolved.md.
""")
report('R6B',"""# R6B · Reading edition

The second pass records 139 operations. Of these, 47 are contextual word distinctions, 22 concern boundaries and 70 concern other style decisions. In 39 contrasts the sense is the second of two things. Temporal uses of later remain. Eight nouns denoting counsel become advice. Verb uses of advise remain.

Eighteen run-in summaries were separated from their following text. Some continue existing headings. Detached summaries now participate in navigation. Chapter XVII’s divided heading retains both fragment targets. Chapter IX groups science of Engineers as one discipline. Chapter X recovers paragraph boundaries. The original cover, title treatment, chapter small caps, quotation styling and long rhetorical periods remain.

The editorial statement precedes the historical transcription account. Greek in VII and XLII now has explicit language markup. Latin examples include the contrasting promises in XIV and the verse in XXXVIII. The reference corrections belong to R6A. Punctuation here clarifies the scope of recovered clauses, paired citations, lists and appositions. Further discretionary revision was limited while textual questions remain.
""")
report('house-style',"""# House style · R6

1. Preserve Hobbes’s vocabulary, rhetorical order, inflections and audible distinctions. Keep doeth and heareth. Use British spelling and close established compounds where sense and sound survive.
2. Identify the intended word before modernising. Test former and latter against temporal later, advice against advise, and a deliberative council against counsel. Leave meaningful word division in philosophical examples.
3. Prefer the 1651 Head reading supported by context. Check the errata before treating a printer’s error as authorial. Require positive evidence for a substantive change. Log uncertainty instead of silently improving an argument.
4. Preserve the logic of periods, enumerations and qualifications. Restore repeated language if it participates in an inference. Distinguish a copying loop from rhetorical parallelism.
5. Use sentence case, proper names and deliberate technical emphasis. Let CSS supply display capitals. Use a heading for a summary, a paragraph for the argument and a list for a taxonomy.
6. Use q for self-contained direct speech, with marks generated by the reader. Keep long excerpts in blockquote, inset on the left with a fine rule. Mark language changes locally. Retain Hobbes’s wording in biblical and classical quotations.
7. Prefer St. before saints’ names, chap. for an abbreviated chapter reference and chapter then colon then verse for clear biblical loci. Preserve the numbers even when suspect unless a historical reading supports restoration. Record substantive changes separately. Avoid automatic expansion of ambiguous historical abbreviations.
""")
report('unresolved',"""# Outstanding textual questions

| Location or scope | Present decision | Remaining work |
|---|---|---|
| XXXVIII b40 | The Head and Oxford print 65. Gutenberg and Molesworth point to 66. Keep 65 and explain. | Distinguish an authorial slip from a compositor’s error if additional evidence emerges. |
| XLII b7 | The Head gives chapter 13. The definition appears in XVI. Keep 13 with an editorial note. | The intention behind the numeral remains uncertain. |
| XXX and XXXVI, IDs 6814 and 8369 | Read deferred and led with grammatical and Molesworth support. | These are probable contextual readings of historical spelling. |
| VI, XV, XXXIX, XLII and XLV | Retain remaining transliterations except the verified examples. | Check breathings, ligatures and word boundaries individually against print before extending Greek restoration. |
| Marginal citations and overlapping summaries | Preserve uncertain placements and inherited references. | The heading and margin streams are not a one-to-one map of page furniture. Verify the remaining unmatched notes against image positions. |
| IX | Preserve a nested list version of the foldout. | The alignment cannot compare an image with a list directly. The print layout and precise branch punctuation are not reproduced. |

The 790 rows in residual-screen.tsv are a review queue, not 790 established defects. They include 178 unclassified variants or boundaries, 55 Greek or transliteration groups, 80 numeral or reference groups, and 477 groups in which one historical witness supports the project side. Inspect raw collation.tsv for surrounding alignment and classification.tsv for all groups. Many candidates concern abbreviations, orthography or transcription noise. Some are already treated stylistically in R6B. Other screens may also contain false negatives.

The pass does not certify every punctuation decision, foreign expression, numeral or small discrepancy. Oxford’s reprint and electronic files are related witnesses. Neither they nor Molesworth establish an independent stemma. Additional image checks are warranted before claiming a critical text.
""")
report('provenance',"""# Provenance and clean-room record

The textual inputs were Project Gutenberg 3207, this project’s prior files, its supplied editorial directions, and three historical witnesses. No University of Adelaide text, scan, comparison output containing its readings or derivative transcription was obtained or consulted for this implementation. No target of matching another modern text was used. Earlier editorial instructions supplied general principles. The separate general R6 assessment mentioned in the directions was not attached here. The supplied restoration brief is archived as instructions.md.

- [Smithsonian Libraries](https://library.si.edu/digital-library/book/leviathan00hobba) and [its deposited copy](https://archive.org/details/leviathan00hobba). London, Andrew Crooke, 1651. Smithsonian call number 39088001833995. The record identifies the first issue as public domain. PDF leaf 7 shows the floral head ornament. OCR was a locator only.
- [Oxford Clarendon](https://oll.libertyfund.org/titles/smith-leviathan-1909-ed). First issued in 1909 with W. G. Pogson Smith’s essay. The supplied scan and OLL EPUB record reprints through 1965. Treat this as the Oxford textual tradition. It is not verified as an original 1909 impression.
- [Molesworth, English Works III](https://oll.libertyfund.org/titles/hobbes-the-english-works-vol-iii-leviathan). London, John Bohn, 1839. The title identifies the editor and volume. The scan lacks a usable text layer. Computational comparisons use the OLL electronic text.
- [Gutenberg](https://www.gutenberg.org/ebooks/3207). The inherited notes describe a Pelican intermediary. The current edition preserves those notes as historical documentation.
- Wikisource was screened at the catalogue and title level and excluded as a textual witness. Bibliographic checks about the name Head and Charles II used [Columbia](https://online-exhibitions.library.columbia.edu/exhibits/show/cc/hobbes) and [Folger](https://celm.folger.edu/authors/hobbesthomas.html). They supplied no editorial readings.

Only the public-domain historical text was used for restoration. The sources’ modern packaging, scans and editorial essays are excluded from the distribution. No blanket rights claim is made for digital reproductions. The build retains the inherited project revision date, a fresh edition identifier and explicit historical source attribution.
""")
report('validation',"""# R6 · Validation

EPUBCheck 5.2.1 reports zero fatal errors, errors, warnings and informational messages. The archive passes CRC and mimetype checks. All 57 XHTML documents parse. All 750 anchors resolve. All R5 IDs remain, with unique IDs inside each document and valid heading references.

The audit reconstructed 2,082 ordered blocks from the packaged book with generated quotation marks included. These equal the edited strings. The two stage logs replay and reverse exactly. Both word-level comparisons reconstruct both endpoints. There are 475 groups across 315 blocks relative to reviewed R5 and 45,863 groups relative to Gutenberg. Each of Gutenberg, R5, R6A and R6B has one doeth and six heareth tokens.

The package contains 718 q elements, 19 blockquotes, 60 definitions, 88 Latin and three Greek language spans. No nested q or redundant literal double marks inside q were found. The five-paragraph passage in XXXVIII retains its continuous quotation. The SVG bytes match R5.

Edge 159 opened the extracted XHTML at widths of 320, 390 and 960 pixels. The test found no horizontal page overflow, parser error or missing quotation-style definition. The cover was fitted to the viewport for inspection. This is a browser test. Device-specific pagination, native EPUB cover handling, assistive technology and Ace by DAISY were not verified. The reports and machine logs distinguish these limits from the EPUBCheck results.
""")
with ZipFile(out/'R6-audit.zip','w',ZIP_DEFLATED) as z:
 for f in out.iterdir():
  if f.is_file() and f.suffix in ['.txt','.md','.tsv','.epub']:z.write(f,f.name)
 for name in 'instructions.md corpus.py download.py fetch.py extract.py pages.py proof.py align.py prepare.py select.txt readings.txt prepared.json edit.py markup.py build.py book.css audit.py compare.py render.cjs register.py reports.py epubcheck.log audit.log render.log r6a.json'.split():
  z.write(name,'edition-source/'+name)
with ZipFile(out/'R6-audit.zip') as z:assert z.testzip()==None;print(len(z.namelist()))

