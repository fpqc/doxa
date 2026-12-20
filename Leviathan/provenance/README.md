# Leviathan · independent reading edition

The source is [Project Gutenberg 3207](https://www.gutenberg.org/ebooks/3207), EPUB3, credited to Edward White and David Widger, updated 17 September 2025. Source EPUB SHA-256 is A6CCAF6BEA85D46D118A5E05B0B741746027B42EC1D8C703286CECDE920FA219. No Adelaide text was consulted.

## Second opinion

Start with spellings.tsv. Review each substitution for sound, stress, syllable count, grammar, and meaning in Hobbes's English. Flag any doubtful replacements, especially false friends, names, foreign words, and contractions. Preserve early modern inflections and word order. Consider closed and open compounds only when the meaning stays the same. Return the original spelling, proposed correction, reason, and affected locations. Use word-diff.tsv for context when one spelling could have multiple senses. Check review.html for missed changes.

## Reading the files

- spellings.tsv groups 11,034 edits into 1,401 lower-case pairs. The sample keeps the source case. The review column flags compounds and changes to inflected verbs.
- word-diff.tsv gives every replacement in reading order. The original and revised columns preserve case. Context marks the edit as [-original-]{+revised+}. The two numeric columns start at 1 within each section and block respectively. Words are Latin alphabet runs A-Z or a-z with internal hyphens. Apostrophes and numbers separate tokens. A compound opening into two words counts as one replacement.
- review.html opens offline. Pick a section to compare paragraphs or show only changed blocks. The numbers match the block column. Headings count as blocks. Chapter IX's outline counts as one block.
- book.css is identical to the stylesheet in Leviathan.epub.

The comparison covers the title and imprint, dedication, introduction, four part headings, all 47 chapters, and the review and conclusion. It excludes duplicate title material, boilerplate, navigation and the unchanged transcriber's notes, which follow the main text. Whitespace is normalised. The chapters and margin headings support navigation. Chapter IX uses nested lists. Gutenberg's transcription encodes some emphasis through capitals, so the edition preserves those capitals without guessing the original italics.

This is an editorial draft for review. EPUBCheck 5.2.1 reported zero errors and warnings. Replaying all replacements reproduced the revised blocks. Those checks cannot establish historical pronunciation or resolve every ambiguous reading.
