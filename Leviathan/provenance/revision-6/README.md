# Thomas Hobbes · Leviathan · R6 Reviewed

Start with Leviathan-r6-reviewed.epub. For a second reading give the reviewer the R5 Reviewed and R6 Reviewed EPUBs and review-for-model.txt. Add emendations.tsv for the textual rationale and unresolved.md for limitations. The full Gutenberg comparison is word-diff.tsv.

## Contents

- R6A.md and emendations.tsv cover textual restoration. The intermediate R6A text is preserved as ordered section, block, text triples in edition-source/r6a.json in the audit package.
- R6B.md, modernization.tsv and house-style.md cover modernisation and structure.
- validation.md records checks and limits. provenance.md identifies sources and isolation. fingerprints.tsv records SHA-256 values.
- coverage.tsv reports token counts. collation.tsv preserves all four readings for aligned differences. classification.tsv supplies normalised keys. residual-screen.tsv is a conservative filter for further work.
- revision-diff.tsv and review-for-model.txt give the same 475 word-level groups. Character offsets are zero-based Unicode code points in the specified block, with generated quotation marks counted. Use the stage logs in file order on the evolving text and in reverse order to undo. Fields may contain significant spaces. Read as UTF-8 TSV with standard CSV quoting.

## Rebuild

Keep the untracked Leviathan project tree, including Gutenberg, R2 through R4, R2 replay.tsv and revision-5-reviewed. The audit archive is relative to revision-6. In edition-source run python build.py then python audit.py with Python 3. The build uses frozen prepared.json and readings.txt. For fresh collation run download.py, extract.py, pages.py, align.py, prepare.py and register.py with the frozen witnesses matched against fingerprints.tsv. Use requests, beautifulsoup4, rapidfuzz and pypdfium2 as required. Run pages.py with PDFium and proof.py with PDFium and Pillow. render.cjs uses local Windows Edge and Playwright paths. The archive excludes source scans, third-party EPUBs and temporary captures. The original witnesses and earlier editions stay in the workspace.
