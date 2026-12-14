# Maintaining the Doxa patch stack

The fork is [fpqc/doxa](https://github.com/fpqc/doxa), and its default branch is `Doxa`. The upstream repository for pull requests is [Aryan-Raj3112/episteme](https://github.com/Aryan-Raj3112/episteme).

## Deferred EPUB reader host refactor

The [refactoring guide and progress tracker](docs/epub-reader-refactor.md) covers `EpubReaderScreen.kt` and `EpubReaderHost`. Leave the project paused until the user explicitly resumes it. When active, update its tracker at each checkpoint. For this project, the guide takes precedence over conflicting patch-stack rules. Doxa may diverge in host orchestration while keeping upstream renderer improvements portable. Preserve ancestry, attribution and licensing.

Develop each change on the narrowest branch that can implement and test it. Start an independent feature or fix at the selected `upstream/main` commit. Start a dependent topic at its actual prerequisite. When behavior exists only through the interaction of two features, merge their canonical topics on an integration branch and implement the interaction there.

Each logical patch has one canonical implementation in the ancestry of `episteme-mod`. This rule also applies to its successor, `Doxa`. The published `episteme-mod` and older topic refs remain available for comparison pending approval of the cleaned history.

## Branch ownership

The following branches start directly from the selected upstream revision.

| Area | Canonical topics |
| --- | --- |
| Page-turn animation | `codex/page-turn-styles` |
| Manual navigation and speech synchronization | `codex/read-aloud-sync` |
| Compact Read Aloud player UI | `codex/read-aloud-controls` |
| Page previews and overview browsing | `codex/clean/page-overview` |
| Empty toolbar, footer page counts, seek controls, slider clearance after a jump | `codex/clean/bottom-toolbar`, `codex/clean/footer-pages`, `codex/clean/seek-bar`, `codex/clean/slider-jump-padding`, respectively |
| CSS quotation rendering, paginated speech chunks, EPUB 3 navigation parsing | `codex/epub-css-quote-repro`, `codex/paginated-tts-chunks`, `codex/epub3-navigation-toc`, respectively |

Keep Play Books animation and Read Aloud Sync independently applicable. Keep each parser or speech regression test with the topic that fixes it.

In the table below, short branch names expand to `codex/clean/<name>`. Inputs are listed in reconstruction order.

| Dependent or integration branch | Canonical inputs | Behavior owned here |
| --- | --- | --- |
| `sync-preference` | `codex/read-aloud-sync` | Remember the user's Sync choice across sessions. |
| `overview-sync` | `page-overview` + `codex/read-aloud-sync` | Pause speech on overview entry, hold the passage while browsing, and resume at the selected page. |
| `overview-toolbar` | `page-overview` + `bottom-toolbar` | Position the preview and player when the toolbar frees space. |
| `epub-navigation` | `overview-toolbar` + `seek-bar` + `footer-pages` + `slider-jump-padding` | Coordinate slider and footer clearance with the visible toolbar height. |
| `epub-ui-sync` | `overview-sync` + `sync-preference` + `epub-navigation` + `codex/read-aloud-controls` | Combine persistent Sync and navigation, preserve the reader's render callback boundary, and wire Sync to the compact locate pin. |

Assemble the release from `codex/clean/epub-ui-sync`, then merge page-turn styles, the CSS quote fix, paginated speech chunks, and EPUB 3 navigation. Resolve shared processing-cache version changes here when multiple parser fixes require invalidation. Apply Pixel preferences, OSS branding, and this guide last as separate downstream commits. Keep these commits out of topic branches and upstream submissions.

## Updating from upstream

1. Fetch the remotes. Record the current upstream base, canonical tips, integration tips, release tree, and live PR heads. Create local backup refs before rewriting. Preserve branches associated with upstream PRs. If a PR needs a different base for local integration, prepare a local successor and use that copy consistently throughout the candidate graph.
2. Check which patches upstream already contains. Use `git cherry -v` and `git patch-id --stable` to find equivalent diffs. Inspect source and regression tests for squashed or edited equivalents. A changed hash or subject alone cannot establish whether a patch is new.
3. Rebase each surviving independent topic once onto the new upstream base. For a dependent topic, replay only its own commits onto its updated prerequisite, for example with `git rebase --onto NEW_PREREQUISITE OLD_PREREQUISITE LOCAL_SUCCESSOR`. Compare the old and new topic ranges with `git range-diff`.
4. Reconstruct every affected integration branch on a fresh local ref from its updated inputs in the table above. Use explicit merges. Inspect each old merge with `git show --remerge-diff OLD_MERGE` and carry forward the compatibility behavior that still applies. Never merge a rewritten topic into an integration tip containing its previous incarnation. Rebuild dependent integrations through the release branch.
5. Review the candidate with `git log --graph --oneline NEW_BASE..CANDIDATE`. Check that each selected topic tip is an ancestor, inspect stable patch IDs for duplicate non-merge patches, and review merge resolutions for edited equivalents. If the graph contains two rebased or cherry-picked copies of one logical patch, rebuild from the first affected integration. A revert or an empty reconciliation merge leaves both copies in history.
6. Compile the affected topics and run their regression tests both independently and on the integrated candidate. For a history-only reconstruction, require an empty `git diff --exit-code OLD_RELEASE CANDIDATE --` and identical Git tree hashes. For an upstream update, review the expected source changes against the new base. Validate an optimized Android release by opening an actual EPUB.

Keep reconstructed refs local for review. Publishing rewritten history, force-pushing, or deleting a remote branch requires explicit approval.
