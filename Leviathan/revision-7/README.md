# Leviathan · Doxa reading edition · R7

Leviathan-r7.epub is the reading copy. R7 identifies the internal revision. The project started from [Project Gutenberg 3207](https://www.gutenberg.org/ebooks/3207). This revision uses R6 Final directly. The incomplete R6.1 screen is excluded.

## Review

Use review-for-model.txt for the 166 R6 Final to R7 changes. Each JSON array includes section, canonical block, old and new offsets, readings, surrounding words and reason. word-diff.tsv records the same changes. Gutenberg-R7.tsv contains 45,752 word and punctuation groups from the original baseline. For both comparisons, apply rows within each block from the end backwards using Unicode code point offsets. Semantic quotation marks are counted. Preserve spaces with a UTF-8 TSV reader using CSV quoting. apparatus.tsv accounts separately for navigation, editorial and other supplementary text.

Independent reviewers consulted the University of Adelaide edition. The implementing editor received their recommendations and did not consult Adelaide’s text or adopt it as a witness. The restoration compares Gutenberg with the [Smithsonian 1651 Head](https://library.si.edu/digital-library/book/leviathan00hobba), [Oxford 1909 tradition](https://oll.libertyfund.org/titles/smith-leviathan-1909-ed) in a later reprint and [Molesworth 1839, volume III](https://oll.libertyfund.org/titles/hobbes-the-english-works-vol-iii-leviathan). See SOURCES.txt for the earlier provenance statement.

## Evidence

provenance.tsv records 682 operations across the three earlier passes. It includes the spelling and formatting decisions for completeness. The offsets refer to evolving text. The replay recovers all 2,082 blocks of R6 Final. R5-R6-index.tsv maps all 725 net differences to the operation numbers, including spans that touch more than one operation. judgement.tsv separates 149 editorial decisions. The remaining 533 cite 268 Smithsonian PDF leaves by operation and 265 Molesworth page locations by operation. These are counts of edits, not distinct pages. The leaves come from the R6 image checks. Molesworth pagination comes from the electronic edition’s page markers and matching context. Sources support readings, with editorial spelling and punctuation. An empty alignment between brackets indicates deleted material. Greek accentuation is editorial.

## Reading decisions

- The name list used the Molesworth capitalisation screen, followed by contextual review. There are 103 capitalisation changes and 62 spellings. The linked note in XXXVIII preserves printed chapter 65 and points to Isaiah 66:20–21, as in Molesworth p. 454.
- Both mentions of Ursicinus agree with the Smithsonian leaves 305 and 307, Oxford and Molesworth pp. 530 and 535. [Ammianus XXVII.3.12](https://www.thelatinlibrary.com/ammianus/27.shtml) has the variant Ursinus. This external name check supplies no change to Hobbes.
- retained.tsv lists forms retained for sound, vocabulary, quotations and grammar. This includes the historical articles, substract and its derivatives, middest, throughly, scutchions, romants, unsufficient, uncapable and the quoted slipt. Thummin follows the Oxford spelling. No changes to hyphenation or italics.
- keep.tsv checks the protected forms case-insensitively. The broad suffix check counts all words ending eth and est, excluding the five past participles profest, possest and exprest which become professed, possessed and expressed. Raw est endings therefore go from 468 to 463. The only other spelling difference within that suffix is nerest to nearest. No second-person inflection is changed.

## Design and rights

The Doxa team dedicates all rights it owns in this edition, including the text, design, illustrations and branding, under [CC0 1.0 Universal](https://creativecommons.org/publicdomain/zero/1.0/). Third-party rights remain unaffected. The original unmodified Cormorant SC SemiBold and its [OFL 1.1](https://github.com/google/fonts/tree/main/ofl/cormorantsc) are embedded. The painted cover was generated from the Smithsonian engraving. The interior uses the [British Museum impression 1858,0417.283](https://commons.wikimedia.org/wiki/File:Leviathan_frontispiece.jpg), straightened and cropped. The final page uses the transparent PNG rendered from the official Doxa SVG and the supplied sleeping Doxa-tan image unchanged. All three GitHub links point to https://github.com/fpqc/doxa.

## Presentation update

The reading figure on the flyleaf is an AI-assisted adaptation of the Doxa concept art. It occupies a separate spine item. The frontispiece and title page follow in order with left and right spread preferences. The final colophon is another separate spine item. It uses a transparent PNG of the Doxa logo rendered from branding/app-icon/source/doxa.svg using ImageMagick with a transparent background at 656 × 624. The sleeping illustration is unchanged. The credit and GitHub address share a paragraph to avoid an orphan line on short screens.

The 695 summary headings retain mixed case in the document. CSS displays smaller capitals alongside full-sized initials so a reader substituting a generic font can preserve the distinction. Small-cap styling is reversible. No wording of the reading text has changed since the first R7 package. The updated package has its own identifier.

## Checks and reproduction

EPUBCheck 5.2.1 passed with zero warnings or errors. The structural checks cover 62 XHTML files, 962 internal references including 895 anchors, 71 linked notes and returns, 719 inline quotations and 19 block quotations. The diffs reverse exactly. Edge tested all documents at widths 320, 390 and 960, including the chapter XX and XXXVIII note round trips, image loading, heading fonts and three visible GitHub links. Native device pagination and external browser launches were not tested.

From revision-7/edition-source run python -B build7.py and python -B cumulative.py. Both use the preserved project tree. For a new evidence alignment run prep.py with Beautiful Soup and the historical EPUBs, then ledger.py. package7.py adds comparator disclosures and produces the review archive and checksums. Precomputed reports are included. The optional render.cjs test uses Playwright with local Windows paths. The archive inventory in provenance preserves historical line endings.
