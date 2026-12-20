# Leviathan R6 — Independent Textual Restoration and Editorial Modernization

## 1. Objective

Continue development of our independently modernized edition of Thomas Hobbes's *Leviathan*, using Leviathan R5 Reviewed as the implementation baseline.

The objective is to produce a professionally edited, textually reliable, semantically sophisticated reading edition that preserves Hobbes's authentic language, philosophical terminology, grammatical forms, pronunciation, prosody and rhetorical structure.

The existing R6 Independent Editorial Assessment and Supplemental Modernization Specification remains applicable. However, textual integrity must now receive substantially greater priority.

Project Gutenberg #3207 should no longer be assumed to be a definitive or error-free textual authority. Historical electronic transcriptions can contain inherited omissions, typographical errors, corrupted words and other defects that survive subsequent modernization.

R6 must therefore distinguish fidelity to our immediate electronic source from fidelity to Hobbes's original work.

## 2. Mandatory clean-room isolation

You are the implementation side of a clean-room editorial process.

You must remain independent of the University of Adelaide edition of *Leviathan*.

Do not obtain, consult, download, search, extract or compare that edition. Do not consult derivative editions or electronic transcriptions whose textual provenance can be traced to it.

All textual corrections and editorial decisions must be independently justified using permitted historical sources, linguistic evidence and general editorial principles.

Do not attempt to reconstruct or approximate any particular modern edition.

Our objective is independent editorial excellence, not textual convergence with another modernized edition.

## 3. Permitted textual sources

Use the following sources, subject to verification of their identity, provenance and public-domain status.

### A. Original 1651 printing

Smithsonian Libraries digital facsimile of *Leviathan*, published in London for Andrew Crooke.

https://library.si.edu/digital-library/book/leviathan00hobba

Use an authenticated facsimile of the first printing, preferably the first issue commonly known as the Head edition, as the primary historical textual witness.

Recognize that original printings may themselves contain printing errors, historical inconsistencies and textual variants. Do not assume that every original reading must be reproduced without editorial judgment.

### B. Oxford Clarendon Press, 1909

*Hobbes's Leviathan*, with an introductory essay by W. G. Pogson Smith.

https://oll.libertyfund.org/titles/smith-leviathan-1909-ed

This historical edition is the preferred additional machine-readable witness, provided that its textual provenance and completeness are independently established.

Obtain the available electronic edition and, where practical, its scanned printed counterpart.

Use it for systematic computational collation and identification of potential textual defects.

Distinguish defects in the modern electronic transcription from readings actually present in the historical printed edition.

### C. William Molesworth edition, 1839

*The English Works of Thomas Hobbes*, Volume III.

https://oll.libertyfund.org/titles/hobbes-the-english-works-vol-iii-leviathan

Use this as an additional historical editorial witness, particularly when other sources disagree.

Recognize that Molesworth's editorial interventions do not necessarily represent Hobbes's original readings.

### D. Wikisource transcription of the 1651 edition

https://en.wikisource.org/wiki/Leviathan_(1651)

Use only as a supplementary searchable witness after independently checking its provenance, completeness and transcription quality.

Do not substitute an unverified crowdsourced transcription for examination of an original facsimile.

### E. Existing project sources

- Original, unmodified Project Gutenberg #3207 EPUB.
- Leviathan R5 Reviewed.
- Existing independent modernization specifications and editorial documentation.

Retain Gutenberg as the historical baseline of our project, but not as the final authority for textual correctness.

If any recommended alternative source cannot be obtained or its provenance cannot be established, document the limitation and proceed with the remaining permitted sources.

## 4. Divide R6 into two editorial phases

### R6A — Textual restoration and integrity verification

Establish the textual reliability of our edition before undertaking further discretionary modernization.

### R6B — Editorial modernization and presentation

Apply the existing R6 modernization specification and the supplementary principles below to the verified text.

Maintain separate records of textual restoration and modernization decisions so that these categories remain distinguishable and independently reversible.

Do not discard R5 or restart the edition unnecessarily. Preserve its existing editorial work, semantic markup, navigation and presentation unless a specific defect warrants intervention.

## 5. R6A: Comprehensive textual collation

Conduct a systematic, book-wide computational comparison between:

- R5 Reviewed.
- Original Gutenberg #3207.
- The independently verified 1909 Oxford edition.
- Additional permitted historical witnesses where necessary.

Include the introductory material, all chapters, concluding material and other authorial content.

Develop an alignment procedure capable of distinguishing genuine textual differences from differences in:

- Historical spelling and orthography.
- Capitalization.
- Punctuation.
- Hyphenation and word boundaries.
- Paragraph divisions.
- Marginal headings.
- Quotation markup.
- Footnotes and editorial apparatus.
- Ligatures and Unicode representation.
- Electronic transcription conventions.
- Pagination and line wrapping.

Retain both normalized comparison data and the original source readings. Normalization must facilitate alignment without destroying evidence needed for editorial adjudication.

Investigate all substantive alignment discrepancies, including short discrepancies involving individual words.

Pay particular attention to:

- Missing words, clauses, sentences and paragraphs.
- Accidental duplication.
- Unintended additions.
- Substituted words.
- Broken or incorrectly joined words.
- Misidentified letters and characters.
- Transcription errors that happen to produce valid English words.
- Corruption of grammatical relationships.
- Damaged quotations and citations.
- Corrupted foreign-language material.
- Accidental loss of text during HTML or EPUB restructuring.

Do not assume that agreement between R5 and Gutenberg establishes correctness.

Equally, do not assume that disagreement with a historical witness establishes an error.

Where practical, account for every substantive difference between R5 and the independently verified textual witnesses.

## 6. Classify the provenance of textual discrepancies

For each investigated discrepancy, determine whether it represents:

1. An authentic historical reading.
2. A historical spelling variant.
3. A legitimate modernization.
4. A legitimate editorial or typographic difference.
5. A defect inherited from Gutenberg.
6. A defect introduced during development of our edition.
7. A defect in an alternative electronic transcription.
8. A genuine historical textual variant.
9. An unresolved textual ambiguity.

Distinguish verified findings from probable findings and unresolved hypotheses.

Where historical electronic witnesses disagree materially, examine the relevant printed facsimile whenever practical.

Do not introduce speculative corrections merely because an alternative reading appears more fluent.

If an unusual reading is historically authentic and compatible with Hobbes's intended meaning, preserve it.

## 7. Contextual lexical and grammatical proofreading

A conventional spellchecker is insufficient for this edition.

Conduct dedicated contextual review for cases where a historically spelled, mistranscribed or incorrectly modernized word is also a legitimate modern English word.

Such defects may remain invisible to spelling dictionaries while altering grammatical relationships or philosophical meaning.

Investigate:

- Confusion between grammatical categories.
- Contextually inappropriate function words.
- Incorrect conjunctions and prepositions.
- Pronouns inconsistent with their antecedents.
- Comparatives and comparative constructions.
- Demonstratives and references to previously identified subjects.
- Distinctions between nouns and verbs with historically variable spelling.
- Terminological distinctions that may have collapsed during modernization.
- Historically variable spellings that now represent different modern words.
- Valid English words that are nevertheless syntactically or semantically implausible in context.

Use computational methods to generate candidates, followed by contextual adjudication.

Do not apply blanket replacements to ambiguous forms.

Preserve authentic historical grammar, including verbal inflections and constructions unfamiliar to contemporary readers.

The objective is to correct defects in transmission and modernization, not to correct Hobbes's grammar.

## 8. Residual orthography and modernization

After establishing textual integrity, perform a systematic review of residual obsolete orthography.

Investigate inconsistent treatment of:

- Doubled consonants.
- Silent letters.
- Vowel and consonant variants.
- Inflectional spelling.
- Related word families.
- Historical compounds.
- Prefixes and suffixes.
- Obsolete hyphenation.
- Historical word division.
- Abbreviated forms.

Apply British English conventions where appropriate.

Modernize only when the resulting form preserves the intended word, meaning, grammatical function and pronunciation.

Do not treat historical vocabulary, morphology or pronunciation as mere orthographic inconvenience.

Preserve historical grammatical forms such as “doeth” and “heareth”.

Retain unusual historical words where modernization would replace vocabulary rather than spelling.

Where the distinction between spelling modernization and lexical replacement is uncertain, prefer preservation pending investigation.

Review all automated modernization rules for false positives, interacting transformations and unintended semantic consequences.

## 9. Foreign-language material and quotations

Conduct a dedicated review of multilingual content.

Independently verify:

- Latin passages.
- Greek passages.
- Foreign expressions.
- Historical personal and geographical names.
- Biblical quotations and references.
- Classical quotations.
- Verse.
- Technical linguistic examples.
- Ligatures, accents and special characters.
- Historical abbreviations used in citations.

Check foreign-language passages against the permitted historical facsimiles and reliable independent linguistic resources.

Do not normalize Latin or Greek mechanically using English-language rules.

Do not silently substitute modern translations, contemporary biblical wording or standardized classical texts for Hobbes's own quotations.

Distinguish an authentic historical misquotation from a transcription defect.

Preserve meaningful word division where Hobbes deliberately discusses the formation, pronunciation or interpretation of words.

## 10. Abbreviation and citation consistency

Develop an independent house style for editorially normalizable abbreviations and citations.

Investigate whether inconsistent abbreviations unnecessarily impede navigation or comprehension.

Where appropriate, adopt a consistent system for:

- Chapter references.
- Biblical book references.
- Verse and section references.
- Repeated bibliographical abbreviations.
- Honorifics and titles.

Preserve historically significant or contextually meaningful abbreviations.

Do not silently alter substantive reference numbers.

Where a citation appears incorrect, distinguish Hobbes's original citation from a later transcription error.

Record substantive citation corrections separately from stylistic normalization.

## 11. Punctuation and rhetorical fidelity

Audit the punctuation already present in R5 before making further changes.

Determine whether existing interventions have inadvertently altered:

- The scope of qualifications.
- Conditional relationships.
- Logical dependencies.
- Parallel constructions.
- Enumeration boundaries.
- The relationship between premises and conclusions.
- Rhetorical emphasis.
- Parenthetical scope.
- The cadence of long periodic sentences.

Do not use reduced average sentence length as an editorial success metric.

Hobbes's extended sentences are frequently integral to his method of reasoning and rhetorical expression.

Retain or restore meaningful syntactic relationships even when the result is a long sentence.

Modernize punctuation judiciously to improve intelligibility without rewriting the author's argument.

Apply consistent typographic conventions for dashes, parentheses, quotation marks, ellipses and adjacent punctuation.

Investigate paragraph boundaries that may have been introduced accidentally through electronic transcription or semantic restructuring.

## 12. Capitalization and terminological integrity

Apply an independently defined capitalization policy appropriate to a modern scholarly reading edition.

Distinguish ordinary historical capitalization conventions from deliberate conceptual emphasis.

Exercise particular care with philosophical, political, legal, scientific and theological terminology.

Do not mechanically lowercase or capitalize terms without considering their function in context.

Ensure that distinctions between general categories, institutions, offices, individuals and defined concepts remain intelligible.

Preserve capitalized display titles and chapter headings, with appropriate small-cap typography where suitable.

Do not confuse the semantic representation of a heading with its visual styling.

## 13. Semantic EPUB and professional presentation

Preserve and improve R5's existing semantic EPUB structure.

Review:

- Heading hierarchy.
- Chapter and part boundaries.
- Marginal summaries.
- Paragraph integrity.
- Genuine inline quotation markup using `<q>`.
- Genuine block quotations using `<blockquote>`.
- Nested quotations.
- Definitions.
- Lists and enumerations.
- Verse.
- Tables and diagrams.
- Language identification.
- Internal links.
- Navigation.
- Accessibility.
- Metadata.
- Reading-system compatibility.

Use semantic elements according to their actual function rather than merely their visual appearance.

Ensure that quotation marks generated by styling do not duplicate literal quotation marks.

Verify that quotations spanning multiple paragraphs remain structurally and typographically coherent.

Ensure that the reading order remains correct even when CSS is disabled or unsupported.

Test the cover and other graphical assets across representative reading systems. Do not replace SVG solely because it is SVG; investigate actual compatibility.

Validate the EPUB using EPUBCheck and, where practical, an accessibility validation tool such as Ace by DAISY.

## 14. Editorial documentation and provenance

Provide a new editorial statement explaining:

- The historical textual sources consulted.
- The relationship between those sources and our edition.
- The scope of orthographic modernization.
- The preservation of historical language and grammar.
- The treatment of textual defects.
- The treatment of punctuation.
- The treatment of quotations and multilingual material.
- The distinction between modernization and emendation.
- The limitations of the editorial process.

Preserve appropriate Gutenberg attribution and historical transcription documentation.

Clearly distinguish inherited transcriber notes from our current editorial policies.

Do not allow historical documentation describing earlier electronic conventions to masquerade as a description of the current edition.

Review publication metadata, including rights, edition identification, contributor attribution and publication or revision dates.

Do not invent publication information or make unsupported rights claims.

## 15. Change management

Maintain a complete, independently auditable record of substantive editorial interventions.

For significant changes, record:

- The original project reading.
- The revised reading.
- The editorial category.
- The independent source or linguistic justification.
- Whether the defect was inherited or introduced.
- The confidence level.
- Whether contextual review was performed.

Separate routine orthographic normalization from substantive textual emendation.

Avoid unnecessary modifications to passages that are already satisfactory.

Preserve stable identifiers and internal links wherever possible.

Make the editorial process reproducible and reversible.

Maintain an unresolved-issues register rather than silently choosing speculative readings.

## 16. Implementation priorities

### P0 — Critical: textual integrity

- Verify completeness of authorial content.
- Investigate omissions and unintended additions.
- Identify accidental duplication.
- Resolve independently verifiable textual corruption.
- Prevent further text loss during EPUB processing.

### P1 — High: contextual correctness

- Investigate valid-word transcription defects.
- Resolve contextually incorrect modernization.
- Review grammatical and terminological integrity.
- Verify foreign-language material.
- Investigate inherited source defects.

### P2 — Important: editorial refinement

- Address residual obsolete orthography.
- Improve consistency across related word families.
- Review compounds and abbreviations.
- Refine punctuation while preserving rhetoric.
- Review capitalization and quotation conventions.

### P3 — Professional presentation

- Improve semantic markup.
- Refine typography.
- Verify accessibility and navigation.
- Improve metadata and editorial documentation.
- Test reading-system compatibility.

Complete the critical textual integrity work before undertaking extensive discretionary stylistic changes.

## 17. Acceptance criteria

R6 should not be considered complete until the following conditions have been satisfied, or any exceptions have been explicitly documented:

- All authorial sections have been included in the computational collation.
- Substantive discrepancies have been systematically investigated.
- Confirmed accidental omissions and duplications have been corrected.
- Independently verified inherited transcription defects have been addressed.
- No unexplained substantive textual changes have been introduced.
- Historical grammatical forms and vocabulary have been preserved.
- Modernization has not altered meaningful pronunciation or terminology.
- Multilingual material has received dedicated review.
- Punctuation interventions preserve logical and rhetorical relationships.
- Semantic markup does not introduce, duplicate, conceal or remove authorial text.
- Internal links and navigation resolve correctly.
- EPUB validation has been completed.
- Editorial provenance and substantive corrections are documented.
- Remaining uncertainties are clearly identified.

Do not claim exhaustive manual proofreading unless it has actually been performed.

Distinguish computational coverage from contextual verification.

Do not evaluate success by similarity to any prohibited modern edition.

## 18. Required deliverables

Produce:

1. Leviathan R6 Reviewed EPUB.
2. A textual restoration report documenting R6A.
3. An editorial modernization report documenting R6B.
4. A substantive correction and emendation log.
5. An unresolved textual questions register.
6. An updated editorial house style.
7. An EPUB validation and regression-testing report.
8. A clean-room provenance and compliance statement.

Reports should distinguish independently verified corrections from discretionary editorial decisions and unresolved questions.

Preserve intermediate versions and the original supplied files.

## 19. Governing editorial philosophy

Our edition should allow readers to encounter Hobbes himself with as little unnecessary orthographic friction as possible.

Modernization must serve the text rather than replace it.

The edition must preserve historical grammar, vocabulary, pronunciation, philosophical distinctions, rhetorical cadence and argumentative structure.

Textual restoration must be evidence-based.

Editorial modernization must be conservative where meaning is at stake and systematic where changes are demonstrably orthographic.

Where readability and textual authenticity conflict, prefer textual authenticity unless there is compelling independent justification for intervention.

The desired result is not simply a cleaner version of Project Gutenberg, nor a reconstruction of another modern edition, but an independently established, professionally modernized reading edition of Thomas Hobbes's *Leviathan*.

Begin by obtaining and verifying the permitted historical witnesses, inventorying the existing EPUB and undertaking systematic textual collation. Proceed independently without requesting further editorial guidance unless a genuinely consequential editorial policy decision cannot be resolved from these instructions.