# Leviathan · Third reading edition

Open Leviathan-r3.epub to read, or review.html to compare the two independent editions offline. The review starts at the introduction. Switch chapters with the arrows or search across the book. The Corrections and Review candidates filters cover the whole book. The Full text option includes unchanged paragraphs.

## Editorial decisions

Gutenberg 3207 is the source. R2 supplied the working text and paragraph structure. Reversing the R2 ledger recovered the source wording, and I checked the continuous text from the dedication through the conclusion against Gutenberg itself. This pass used the supplied R3 specification and an English syntactic parser. I did not consult Adelaide or any other modern edition.

R3 uses British spelling, sentence case for chapter and marginal headings, and lower case for ordinary philosophical and political terms. Generic offices normally take lower case. Names, titles used with names, named scriptural works and divine designations retain capitals. The transcription represents some original italics as capitals, so this edition cannot reliably restore all of Hobbes’s emphasis. Selected Latin terms have language markup. The Latin verse and Chapter IX’s classification retain their separate structures.

Short asides can take commas. Substantial qualifications keep parentheses. I retained the extended sentences and much of the rhetorical punctuation, including the accumulation in Chapter XIII. The edition preserves historical inflections. I kept ambiguous forms such as *wandring* when inserting an additional vowel could invite a change of rhythm. The marginal summaries remain anchored to their original passages as quiet italic headings in the navigation hierarchy. The source transcriber’s notes remain separate and describe the original transcription.

## Evidence and limits

R3 is a review edition. The full book received contextual processing and automated comparison. I inspected selected passages, including comparative conjunctions, quotations, definitions and rhetorical sequences. I have not individually adjudicated every sentence, foreign expression, name, or punctuation mark. Automated analysis can misread seventeenth-century syntax and cannot establish historical pronunciation.

There are 21 accepted repairs. Fourteen address double quotation boundaries, six address malformed spellings, and one repairs a duplicated stop inside a citation. Five uncertain readings retain their wording. The quotation that runs from Chapter XXXVIII blocks 35 through 39 is one multi-paragraph quotation. The review queue records 835 potential punctuation boundaries and 42 lexical or prosodic candidates across 558 blocks. These are screening results. Many identify a legitimate comma or a deliberate preservation.

## Files

- revision-diff.tsv compares R2 with R3. It contains 38,114 groups, including 31,028 changes of case.
- word-diff.tsv compares Gutenberg with R3. It contains 43,514 groups. Both comparisons use token alignment and retain intervening punctuation and whitespace, so counts are groups rather than counts of words. A mixed group has one primary category. The independent lexical and correction records provide more detail.
- lexical.tsv isolates changes to lower-case word sequences from R2. Punctuation is excluded, so apostrophes can appear as token boundaries. Word numbers start at 1 in the R2 block.
- corrections.tsv records the evidence, decision and confidence for each proposed repair. The readings identify the local intervention before subsequent house styling.
- review-queue.tsv and summaries.tsv identify candidate passages and all 671 marginal summaries.
- edition-source contains the specification, Python code, cached parsing data, stylesheet, test fixtures and validation logs in the repository.

## Reproduction and checks

Run from edition-source in the repository, keeping Gutenberg-3207-original.epub and revision-2 in their existing positions. The cached parses use spaCy with en_core_web_sm 3.8.0. Rebuilding from the cache uses Python 3.13 and its standard library.

    python -B build.py
    python -B compare.py
    python -B check.py

Each TSV position uses a stable section and one-based block number. The block ID in the EPUB is b followed by that number. The two main diffs use zero-based Unicode character offsets within the normalized block. Preserve spaces in the before and after fields. Applying the edits in reverse order at the R3 offsets reproduced both input texts exactly. The comparison excludes repeated navigation, transcriber notes, duplicate title material and distribution boilerplate.

The regression suite passed 30 cases. The lexical check found no unapproved token sequences under the declared rules. All 2,082 blocks, 47 chapters, 671 summaries, and 726 navigation targets were verified. EPUBCheck 5.2.1 reported zero warnings and errors. Browser checks covered review filters, search, and one chapter at a narrow viewport. No device test or application integration was performed.

R3 EPUB SHA-256

    a3f7df49f50618037f6c0654924655a068970998f8fb424694cb7646befaa180
