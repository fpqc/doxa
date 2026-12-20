# Leviathan · R5 after punctuation review

All 56 original flags were read in their 51 full paragraphs. The earlier R5 remains in the adjacent revision-5 directory. No other edition was consulted in this review. The R5 history includes a reviewer’s aggregate comparison with Adelaide. This pass used the existing work, its ledgers and the Gutenberg baseline.

## Files for a second opinion

Send Leviathan-r5.epub and review-for-model.txt for the complete R4 to reviewed R5 comparison. For this last pass alone use final-pass.txt. Both are UTF-8 text with one JSON array per word-level change after the introduction and column names. For a blind read supply the EPUB first.

Open review.html locally and select All reviewed passages to see every flagged paragraph, including those left unchanged. The two columns show R5 before and after this last pass. Formatting changes are visible in the EPUB. A dot marks a reviewed block.

## Decisions

- decisions-56.tsv contains every flag in the original order, with a reason and the original context. 41 cases led to changes, 11 readings stand and four alerts matched parts of words. In case 19 the detector also hit the end of a noun, but the comma itself needed attention.
- The 86 groups in review-diff.tsv cover punctuation and eight case changes. Four capitals begin newly separated paragraphs, two mark the name Lot and two follow changes to sentence punctuation. The sequence of words is unchanged when case is ignored.
- Chapter XXXVI now distinguishes the quoted title from the quoted passage across a reference. Four summaries that ran into body prose in XV, XIX, XXII and XLII now have separate headings and navigation links. Their original blocks b7, b25, b19 and b103 anchor the headings. Combine each with its continuation paragraph for comparison. The extraction code in build.py does this.
- The narrower conjunction detector excludes matches inside words. The 19 remaining pattern matches in rescan.tsv were checked individually and linked to their decisions. No punctuation candidate remains open. The separate rare-word inventory is outside this pass.

## Verification

The 17 constructed cases passed twice. All 2,082 blocks match the previous R5 word sequence. All earlier IDs remain. All 730 links resolve. The book has 675 summary headings, 718 inline quotations and 19 block quotations. EPUBCheck reported zero errors or warnings. The four recovered headings were checked at 320, 390 and 960 CSS pixels in Edge. No Doxa device test was performed.

revision-diff.tsv contains 1,142 R4 to reviewed R5 groups. word-diff.tsv compares Gutenberg with reviewed R5. r3-to-r5.tsv compares R3 with reviewed R5. These three comparisons and review-diff.tsv all passed inverse reconstruction. gutenberg-to-r4.tsv is the historical R4 comparison. Offsets start at zero and count Unicode characters in the canonical block. Preserve spaces when parsing fields.

The cumulative R5 ledger in spans.tsv includes earlier passes. Scope and punctuation screens are auxiliary diagnostics. To rebuild, keep the preceding editions in their original relative positions and run python -B audit.py followed by python -B model.py from edition-source with Python 3.13.
