# Leviathan · Fifth reading edition

This is an independent reading text of Thomas Hobbes, based on Project Gutenberg 3207. The editorial focus is how complete sentences read after the changes to punctuation in R4.

## Reading and reviewing

Open Leviathan-r5.epub in your reader. For a side-by-side comparison open review.html locally and select Full text to see unchanged paragraphs too. Search covers both editions. The dot beside a block number points to a possible boundary in review-queue.tsv. A highlighted middle dot within prose denotes an empty position.

For a second opinion send the EPUB and review-for-model.txt. The text file contains the R4 to R5 word diff in UTF-8 JSON arrays after a short header. Add spans.tsv to see the reasoning behind the edits, scope.tsv for context around sensitive changes and review-queue.tsv for outstanding questions. If asking for an independent read, have the reviewer read the book before opening those files.

## House style

Use British spelling, modern possessives, and semantic sentence case. Display title and chapter headings in small caps, with uppercase fallback. Retain historical inflections, vocabulary, repeated conjunctions, word order, and marked elisions. Prefer established compounds when the words function as a unit. Preserve the distinction between a counted unit and an indefinite pronoun. Keep terms apart where word division carries argumentative weight, as with “some what, or some where” in XXXIV.

Use double curly quotation marks and alternate single marks for nested quotations. Punctuate fragments according to their role in the surrounding sentence. Favour a serial comma when it distinguishes parallel members, and retain rhetorical contrast and meaningful repetition. Close em dashes against their text. Preserve citation numbering. Keep explanatory language within the sentence unless a separate proposition clearly begins.

## What to inspect

In I the short explanation of motion stands as a complete parenthesis. In II the account of simple imagination has a distinct explanatory interruption. In XIII an inner aside now uses commas within a longer parenthesis. In XIV the qualification on accusing oneself has both boundaries. In XVIII the explanations of the two kinds of glasses are treated in parallel. In XXVI the account of the sovereign’s authority separates a participial explanation from its predicate. In XLII the chapter reference no longer divides the definition of a person into two sentences. The displayed definition in XLVI remains the complement of the sentence above it.

The lexical ledger includes spelling decisions such as priviledge to privilege, punisht to punished and setling to settling. Read punished with the original contracted rhythm. A speech engine may pronounce some normalised words differently. No new conjectural repairs of function words were made. R4’s two documented repairs remain. Unsettled readings such as “lived one earth” and “his not bound” have been left visible.

## Evidence and limits

The previous edition and its ledgers supply the coordinates. The original Gutenberg EPUB is hash checked and its source text is compared with the reconstructed baseline from dedication through review. The inherited title page lies outside this source equality check. Generated contents, Gutenberg boilerplate and transcriber material do not enter the prose comparison. The source notes are carried forward unchanged.

The reviewer supplied comparative statistics and disclosed consulting Adelaide. I saw the aggregate assessment but did not open or use another edition as a textual reference. No frequency targets or passage mappings from another edition were used. Only the editorial sections I–XI of the supplied assessment are retained in edition-source. This distinction limits any claim of complete prior non-exposure.

The full text was screened computationally. Close reading was selective. A reader should still assess disputed scope and rhythm. A word-level check cannot establish them, and no independent human review or Doxa device test is claimed.

## Audit guide

The 637 editorial spans produce 1,057 word and punctuation diff groups. There are 31 changes to lowercased word sequences. Other changes concern punctuation, case and spacing. The 17 constructed cases in sections 29–32 passed, including the paragraph and a second application to the expected readings. This checks those cases only. The production decisions are anchored to the pinned R4 source. Overlapping changes are rejected or left to the already selected span.

- parentheses.tsv records the first-pass treatment of 1,307 pairs. Of these, 214 take commas, 34 are integrated directly and 17 take paired dashes. Some survivors receive changes to adjacent punctuation in the final pass. The authoritative result is in spans.tsv.
- r4-boundaries.tsv revisits 546 R4 changes to continuative colons and explanatory sentence openings. 451 stand, 63 introduce a sentence and 32 use a comma.
- new-marks.tsv records net additions per span. The complete before and after spans also capture moves. No net new semicolons, parentheses or quotation marks were introduced. A separate scan flags 56 possible boundaries, including valid absolute constructions and references.
- rare-words.tsv screens lower-case forms occurring once or twice outside recognised protected passages. It uses a local 370,105-entry word list. A list match is evidence of spelling, not sense. Lowercase proper names and unmarked foreign forms may still pass the filter. The 140 unresolved forms and four suspected defects are retained for review.
- revision-diff.tsv, r3-to-r5.tsv and word-diff.tsv compare R5 with R4, R3 and Gutenberg respectively. All three were reversed successfully. gutenberg-to-r4.tsv is the unchanged R4 comparison. The category column is a guide. Adjacent marks and changes of case may share a row.
- Tab files are UTF-8. Keep spaces in the change fields. Offsets are zero-based Unicode characters within a block. For generated q punctuation, reconstruct opening and closing marks before comparing. The nested taxonomy, multiple paragraphs and verse use the canonical extraction rules in corpus.py.

All 2,082 blocks, 726 links and 671 marginal summaries passed structural checks. The EPUB retains 717 q elements, 19 block quotations, 60 dfn elements and 81 language spans. The small caps depend on the reading system. EPUBCheck reported no errors or warnings. The review controls and sample chapter layouts were checked in Edge. The browser checks included 320, 390 and 960 CSS pixels.

To rebuild, keep the preceding editions and Gutenberg source in their original positions beside revision-5. From edition-source run Python 3.13 with the following commands. The dictionary hit cache is included.

    python -B audit.py
    python -B model.py

