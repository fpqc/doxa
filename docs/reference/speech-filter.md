# Smart superscript filtering

Read Aloud → Advanced enables this by default. With it off, speech uses the original
visible text. With it on, Doxa blanks probable note markers in a speech-only copy,
one space per UTF-16 unit. Page text, source anchors and sentence IDs stay intact.
The cached projection records ranges regardless of preference. Authored audio
and plain text without formatting are outside this filter.

## Calibration

A local scan found literal sup tags in 122 EPUBs. The comparison sample used
eight recent HTML preprints from each of cs.CL, astro-ph, math, econ, physics
and stat on arXiv, plus 2402.08954v1. Use only labeled examples. Note links,
LaTeXML note marks and sampled endnote runs supply positive proxies. Mathematical
powers (including simple MathML bases with numeric exponents), ordinals, units
and other raised text supply negative proxies. MathML is a stress case for
classification, not a claim of equation narration. Book text stays local.

Split by the SHA-256 of the filename stem modulo four, reserving zero for
evaluation. Cap each training document at 20 observations per class per row.
Omit when the reference count exceeds twice the meaningful count, with at
least 20 observations. Apply rows in order to short decimal numbers, bracketed
numbers, asterisks and daggers. Explicit semantic note markers get link treatment.

| Context | Meaningful | Reference | Action |
|---|---:|---:|---|
| Linked | 1 | 1007 | Skip |
| Technical context | 282 | 29 | Speak |
| Punctuation then digits | 2 | 211 | Skip |
| Punctuation then symbol or brackets | 7 | 26 | Skip |
| Word of at least three Latin letters then digits | 78 | 65 | Speak |
| Same word then symbol or brackets | 9 | 19 | Skip |
| Other digits | 449 | 60 | Speak |
| Other symbols or brackets | 4 | 10 | Speak |
| Outside marker vocabulary | 273 | 61 | Speak |

The exploratory context model on uncapped held-out examples missed 11 of 11,580
probable references and suppressed 2 of 286 probable meaningful examples.
Weighted loss was 15. These are weak labels, heavily dominated by linked EPUB
notes. The split informed development. This is neither a blind accuracy estimate
nor a measurement of the Android pipeline. CSS, nested links and explicit
semantics need separate parser tests.
