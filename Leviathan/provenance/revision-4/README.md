# Leviathan · Fourth reading edition

Thomas Hobbes · 1651 · Project Gutenberg 3207 · British English

## Reading and review

Open Leviathan-r4.epub in a reader or open review.html locally for a side-by-side R3 and R4 comparison. Select Full text to see unchanged paragraphs. The Corrections filter isolates the two textual repairs. Search spans the book. The left number links to a particular block. The dot alongside it marks a block in review-queue.tsv. Within a highlighted change a middle dot denotes an empty string.

For a second opinion, send the R4 EPUB and review-for-model.txt. The latter contains the same 1,842 word and punctuation changes as revision-diff.tsv in JSON arrays with a one-line introduction. Add r3-flags.tsv to review dispositions. For an independent source audit use the unmodified Gutenberg EPUB and word-diff.tsv instead. No comparison edition is required.

## What changed

The R3 comparison has 1,587 punctuation groups, 147 capitalisation changes, 67 compound changes, 39 spelling changes and two proposed source repairs. A group may contain several marks. A sentence break and its capital may appear separately. All 877 previous flags have a row in r3-flags.tsv, numbered from one in R3 order. 388 were modernised, 112 retained on grammatical grounds, 37 protected for voice or vocabulary, 339 deferred and one classified as a duplicate diagnostic. The deferred readings stand. Eight further review items bring the working queue to 347 entries. These are questions for a reader, not a tally of errors. Lexical flag contexts retain the earlier source wording from the original queue.

The strongest interventions concern subject and verb, paired conjunctions, degree, reformulation, and colons that continue an argument. In 133 places a rationale begins a new sentence with For. The connective remains in place. In long periods, an intervening clause may require exactly the comma that a simple subject and verb would lose.

British spelling favours -our, -ise, defence, licence as a noun, judgement, practice as a noun and practise as a verb. Closed indefinite pronouns refer to people or indefinite objects. Counted units, partitives and emphatic distributives may remain open. No modern verb endings were supplied. Forms such as oftner, threatning, fiftly, sixtly and substract are left visible where a modern reading risks a change in sound. The unusual word divisions in the argument about suffixes in VIII are part of that argument.

Two editorial conjectures are recorded in corrections.tsv. In XIV the repeated phrase “transferring of right” supplies local evidence for replacing “or” with “of”. In XXVII the possessive in “as my be made appear” cannot supply the required modal. Both are reversible. The unresolved wording “the other in animal motion” remains, as do depession, exorted, entended and other then preachers.

## Reading samples and limits

The opening account of sense in I now separates the parenthetical rationale from its preceding sentence. The sequence of senses keeps its semicolons. In VI, the names of passions lead their definitions in italics with hanging indents. In XIII, “every one against every one” becomes “everyone against everyone”, preserving the repetition. In XIV the two ways of laying aside a right have parallel punctuation. The discussion of crime in XXVII retains the distinction between intention and outward sign. In XXXVIII the five paragraphs beginning “Look upon Zion” stay together as a single quotation. In XLII the account of Joshua preserves the move from the scriptural voice back to Hobbes. In XLVI the definition of philosophy stands apart from the examples that follow.

This is a computational pass with contextual review of the inherited flags and selected continuous passages. It is not an exhaustive sentence-by-sentence proofread or a scored independent assessment. Diagnostic hits include valid lists, appositions, relative clauses and ordinary uses of “that is”. Deferred in screening.tsv also covers automated hits left outside the focused queue. Categories overlap. Counts measure patterns across the canonical blocks, not certainty or success rates.

## Design and validation

Small caps use the reader’s font, with uppercase fallback. Italic marginal summaries remain subordinate. Nested navigation retains R3’s hidden sublists for a compact visible contents page. Readers may expose these differently. Every summary still has a stable destination. The 717 inline q elements rely on generated punctuation. A reader ignoring quotation semantics and CSS may omit those marks. The 19 block quotations include the verse and the multi-paragraph passage. They have a narrower, right-aligned measure, left-aligned lines and a rule in the current text colour. The book contains 60 dfn elements and 81 Latin language spans. No visual-only tags or inline styles were found. Definitions and foreign-language identification are selective.

All 47 chapters, 671 summaries, 726 navigation links and 2,082 canonical blocks checked. EPUBCheck 5.2.1 produced zero errors and warnings. All 32 constructed sentence cases and the paragraph case passed. No unapproved lexical sequence differences, missing anchors, unexpected unbalanced quotation pairs or encoding failures were detected. The tests compare the full lowercased word sequence after approved spellings, divisions and the two repairs. They also verify digits and historical -eth forms. This cannot prove a punctuation decision preserves every nuance.

Local Edge checks at 320, 390 and 960 CSS pixels covered the title, contents, VI, IX, XIV, XXXVIII, XLII and XLVI with no horizontal overflow. Search and review filters were exercised. No Doxa device test or multi-reader comparison was performed.

## Reproducibility

Offsets count Unicode characters from zero in the named block. Use a UTF-8 tab-delimited parser and preserve spaces. Read rows backwards to undo changes using R4 offsets. Both the R3 diff and the cumulative 44,930-group Gutenberg diff passed forward and inverse reconstruction. The source collation covers the work from dedication to review, excluding the source contents, transcriber material and Gutenberg wrapper. The title is an inherited edition block outside that source equality check. The nested classification has its own extraction rule. Reconstruct q delimiters during extraction and separate block children with a space. Plain textContent alone omits generated speech marks.

The input files are the retained original Gutenberg EPUB, R2 and its replay ledger, R3 and its flag list, and the editorial guidance. No other modernised edition was consulted in producing R4. The supplied specification discloses earlier exposure by its author. That distinction matters to the scope of the clean-room claim.

The untracked edition-source directory includes a frozen grammatical analysis. To rebuild from its position beside revision-2 and revision-3, run the following from edition-source with Python 3.13. The cached analysis avoids a new model download.

    python -B audit.py
    python -B diagnostics.py
    python -B model.py

The tag-aware canonical extraction is in build.py. decisions.tsv records individual edits on R3 coordinates. The word diffs can group adjacent edits differently. variants.tsv counts selected word families. diagnostics.tsv summarises screening.tsv. P-SUBJ covers potential subject breaks, P-COMP complements, P-COORD coordination, P-CORREL paired conjunctions, P-COMPARE comparisons, P-INF possible infinitives, P-SEMIDEP dependent clauses, P-REFORM reformulation, P-REL relatives, P-PART participles, P-ADV adverbs, P-BOUND potential sentence divisions, and P-COLON continuative colons.

EPUB SHA-256 84cdc7ea0c83862835e575df9af6e8b715a5102ce8823b3cc63f8359a87557d6
