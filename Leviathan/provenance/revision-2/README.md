# Leviathan · Revision 2

Open Leviathan-r2.epub to read. To see only what changed since the first independent edition, open revision-review.html, choose a chapter and select “Changed blocks only”. For an early example, choose Chapter VIII and look for White-nesse. The first independent edition and Gutenberg source remain in the parent directory.

## What changed

Compared with the first edition, 879 spans changed. Of those, 746 received a new edit, 101 changed an earlier edit, and 32 returned to Gutenberg. The full comparison against Gutenberg contains 11,748 changes across 1,450 distinct lower-case pairs. A joined phrase counts as one span, so the two diff totals cannot simply be added.

- Possessive readings account for 490 changes, including combined spelling and punctuation edits. Gods of the Heathen remains plural. God’s people is possessive. Biblical citations such as 1 Kings keep their wording. Decisions for ambiguous titles and Gods are tied to the specific occurrence order of the checksum-pinned source.
- 281 changes cover word boundaries and reflexives. The sense of a physical body matters in this book. The expression no Body Politique remains open. I also retained some thing visible where thing names the object represented.
- 76 spelling and grammatical decisions include Mony to Money, Divel to Devil, dyed to died in accounts of death, and fals to falls where the sentence calls for a verb.
- 32 earlier edits were withdrawn. I retained forms such as wandring where another vowel might prompt another syllable. I kept White-nesse and Round-nesse where Hobbes takes words apart, and FREE-MAN where he defines it.

The numbers describe editorial choices, not proof of historical pronunciation. The policy allows conservative spelling changes in English quotations while protecting explicit demonstrations of form. It preserves valid regional variants, existing contractions, rhetorical punctuation, numbering, and source capitalization wherever the word boundaries permit. No separate textual emendation was attempted. One anomalous mens’ remains as printed. The safeguards are specific to this source. They do not establish that every ambiguous possessive, name, foreign expression or historical spelling has been identified.

## Audit files

- revision-diff.tsv gives Gutenberg, the first independent reading and revision 2 side by side, with rule IDs from the supplied specification. Source context comes from Gutenberg alone.
- review.html and word-diff.tsv compare Gutenberg directly with revision 2. Positions count from 1 per section, block, and Gutenberg word. Hyphenated forms count once. Joined phrases use their first word's position. Headings are blocks.
- spellings.csv and spellings.tsv aggregate the full diff. They are descriptive. Do not apply them globally. Captaines and Soveraigns each have distinct plural and possessive outcomes. Other forms can remain unchanged in context.
- protected.tsv records 32 withdrawals and one pre-existing punctuation anomaly. It is a targeted list.
- replay.tsv records every replacement and its zero-based character offset in the revised block. Reverse each block from the end to recover source wording with normalized whitespace. The v1 label identifies decisions retained from the parent word-diff.tsv.
- edition-source contains the supplied general specification, input hashes, Python build and verification scripts, and validation logs. No comparative-edition text was used or consulted for this revision.

## Verification

From edition-source, run Python 3.13 with the command below. Keep the original folder arrangement. The script regenerates the files in revision-2 and checks the pinned EPUB digest. Different compression implementations may produce different ZIP bytes.

    python -B review.py

The check reconstructed 2,082 text blocks, matched the first independent EPUB, reversed the new word changes, checked all 726 navigation targets and confirmed a repeat build produced the validated EPUB byte for byte. EPUBCheck 5.2.1 reported zero errors and warnings. This comparison excludes duplicated navigation, Gutenberg boilerplate and unchanged transcriber notes. The book has not been tested on a physical reader in this pass.
