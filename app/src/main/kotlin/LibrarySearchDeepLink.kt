package io.github.fpqc.doxa

import android.net.Uri
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.ReaderLocator as SharedReaderLocator
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchHit
import io.github.fpqc.doxa.shared.search.SharedLibrarySearchDeepLink

/** Return null for formats that must use the regular library open path. */
internal fun SharedLibrarySearchDeepLink.openTarget(
    uri: Uri,
    item: RecentFileItem,
    recent: RecentFileItem?,
): ReaderOpenTarget? = when (item.type) {
    in PDF_VIEWER_FILE_TYPES -> {
        val page = libraryHitPdfTargetPage(hit, recent?.lastPage)
        ReaderOpenTarget(
            uri, item.bookId, item.type, item.displayName,
            initialPageOverride = page,
            isInitialPageExplicit = page != null,
            librarySearchDeepLink = copy(pdfOriginPage = recent?.lastPage),
        )
    }
    in EPUB_READER_FILE_TYPES -> {
        val origin = libraryHitEpubOrigin(recent)
        ReaderOpenTarget(
            uri, item.bookId, item.type, item.displayName,
            initialLocatorOverride = Locator(
                chapterIndex = libraryHitEpubTargetChapter(hit, origin?.chapterIndex),
                blockIndex = (hit.locator.blockIndex ?: 0).coerceAtLeast(0),
                charOffset = (hit.locator.charOffset ?: 0).coerceAtLeast(0),
            ),
            initialCfiOverride = hit.locator.cfi,
            librarySearchDeepLink = copy(epubOrigin = origin),
        )
    }
    else -> null
}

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
