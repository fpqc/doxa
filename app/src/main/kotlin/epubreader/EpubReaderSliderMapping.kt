package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.EpubPageSpread
import kotlin.math.roundToInt

/**
 * Translation between the EPUB page slider's two spaces.
 *
 * The Android reader drives its slider in 1-based *steps*: spreads once two-page split view is on,
 * book pages otherwise. The shared `SharedMobileEpubSlider` speaks 0-based *book pages* and derives
 * the step count itself, so `EpubReaderPageSlider` needs this translation at its boundary. Kept as
 * plain functions (not inline in the composable) because the split-view half is the part that can
 * silently point at the wrong page.
 */

internal data class EpubSliderBookPage(
    /** Book pages the slider spans. */
    val pageCount: Int,
    /** 0-based book page for the current step. */
    val pageIndex: Int,
)

/**
 * Resolve the current slider step to the shared widget's page space.
 *
 * In two-page paginated mode the step is a spread index and the book paginator supplies the page
 * count. In every other mode the step *is* the page: native vertical reading and per-chapter scroll
 * each carry their own total in [totalPages], and [EpubPageSpread.spreadToBookPage] clamps to
 * whatever count it is handed — so passing it the (possibly still-zero) book paginator total there
 * would pin the thumb to page 0.
 */
internal fun epubSliderBookPage(
    totalPages: Int,
    sliderCurrentPage: Float,
    isTwoPageSpread: Boolean,
    totalBookPageCount: Int,
): EpubSliderBookPage {
    val maxStep = totalPages.coerceAtLeast(1)
    val step = sliderCurrentPage.roundToInt().coerceIn(1, maxStep)
    if (!isTwoPageSpread) {
        return EpubSliderBookPage(pageCount = maxStep, pageIndex = step - 1)
    }
    val pageCount = totalBookPageCount.coerceAtLeast(1)
    val pageIndex = EpubPageSpread
        .spreadToBookPage(step - 1, totalBookPageCount, true)
        .coerceIn(0, pageCount - 1)
    return EpubSliderBookPage(pageCount = pageCount, pageIndex = pageIndex)
}

/** Inverse of [epubSliderBookPage]: the 1-based slider step that shows [bookPage]. */
internal fun epubSliderStepForBookPage(
    bookPage: Int,
    isTwoPageSpread: Boolean,
    totalBookPageCount: Int,
): Int {
    return if (isTwoPageSpread) {
        EpubPageSpread.bookPageToSpread(bookPage, totalBookPageCount, true) + 1
    } else {
        bookPage + 1
    }
}

/** EPUB fragment paths can repeat in different chapters. */
internal val Bookmark.locationKey: String get() = identity?.itemId ?: "$chapterIndex:$cfi"

internal fun overviewBookmarkLimit(smallestWidthDp: Int): Int = when {
    smallestWidthDp >= 400 -> 5
    smallestWidthDp >= 360 -> 4
    else -> 3
}

/** Legacy bookmarks have no timestamp. Use their saved order to break ties. */
internal fun recentEpubBookmarkPages(
    bookmarks: Set<Bookmark>,
    pageByLocation: Map<String, Int>,
    limit: Int = 10,
    origin: Int? = null,
    step: (Int) -> Int = { it },
): List<Int> {
    val recent = bookmarks.toList().asReversed().sortedByDescending { it.createdAtMillis }
        .mapNotNull { pageByLocation[it.locationKey] }.distinctBy(step).take(limit)
    // Keep priority order until the measured track has made its final cut.
    if (origin == null || recent.size < limit || recent.any { step(it) == step(origin) }) return recent
    return recent.dropLast(1)
}
