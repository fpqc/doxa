package io.github.fpqc.doxa

import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.shared.ReaderLocator as SharedReaderLocator
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchHit

/**
 * Pure mapping for library inside-files deep-links ([MainViewModel.openLibrarySearchHit]).
 * Kept free of stores/scopes so it stays unit-testable; the ViewModel only
 * resolves the URI and forwards these params to `openBook`.
 */

/** EPUB landing chapter: hit chapter, else resume, else book start. */
internal fun libraryHitEpubTargetChapter(hit: SharedGlobalSearchHit, resumeChapter: Int?): Int =
    (hit.chapterIndex ?: resumeChapter ?: 0).coerceAtLeast(0)

/**
 * PDF landing page: native page, else slide order for PPTX (slides index on
 * the chapter axis but open in the PDF viewer), else resume. Null keeps the
 * reader's normal resume behavior.
 */
internal fun libraryHitPdfTargetPage(hit: SharedGlobalSearchHit, resumePage: Int?): Int? =
    hit.pageIndex ?: hit.chapterIndex ?: resumePage

/** Saved EPUB position for the jump-history seed; null skips the seed. */
internal fun libraryHitEpubOrigin(recent: RecentFileItem?): SharedReaderLocator? {
    val resume = SourceResume.read(recent) ?: return null
    return SharedReaderLocator(
        chapterIndex = resume.locator.chapterIndex,
        blockIndex = resume.locator.blockIndex,
        charOffset = resume.locator.charOffset,
        cfi = resume.cfi,
    )
}
