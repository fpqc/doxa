package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.snapshotFlow
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.EpubPageSpread
import io.github.fpqc.doxa.paginatedreader.EpubSpreadBlinkTag
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.readablePage
import io.github.fpqc.doxa.paginatedreader.readableStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

// Estimated chapter counts are positive before cached chapter starts are applied.
// Only the observable loading flag tells us when the startup layout is available.
internal suspend fun awaitRestoreLayout(isLoading: () -> Boolean): Boolean =
    withTimeoutOrNull(5_000L) {
        snapshotFlow { isLoading() }.first { !it }
        true
    } ?: false

// The native flow can be ready before the compatibility paginator has
// indexed the page. Still land on an actual flow item so Destination.complete
// can enable saves. The caller gives an authored destination priority.
internal fun BookPaginator.verticalRestoreTarget(page: Int): Locator =
    getLocatorForPage(page) ?: Locator(findChapterIndexForPage(page) ?: 0, 0, 0)

internal data class RestoreDestination(val bookPage: Int, val spread: Int)

/** Resolve within one paginator lifetime. The caller owns scrolling and when saves resume. */
internal suspend fun BookPaginator?.resolveRestoreDestination(
    currentLocator: () -> Locator?,
    switchChapter: () -> Int?,
    initialChapter: Int?,
    twoPage: Boolean,
    spreadCount: () -> Int,
): RestoreDestination {
    if (this != null) {
        val ready = awaitRestoreLayout { isLoading }
        Timber.tag(TAG_EPUB_PAGINATED_OPEN_DIAG).d("restore_wait_done ready=$ready total=$totalPageCount")
    }

    // A renderer switch can supply a more precise location during startup.
    val locator = currentLocator()
    val page = locator?.let { this?.readablePage(it, twoPage) } ?: run {
        // After a resize, the current locator may be hundreds of chapters
        // beyond the book's opening position even when its block disappeared.
        val chapter = switchChapter() ?: locator?.chapterIndex ?: initialChapter ?: 0
        val start = this?.readableStart(chapter, twoPage)
            ?: initialChapter?.takeIf { it != chapter }?.let { this?.readableStart(it, twoPage) }
            ?: 0
        Timber.tag(TAG_EPUB_PAGINATED_OPEN_DIAG).d("restore_resolve_stable_fallback chapter=$chapter page=$start")
        start
    }

    // Clamping before the pager catches up would lose the intended spread.
    // Earlier files may finish while we wait for the facing page or pager.
    // Keep the slot relative to the same moving origin as the live viewport.
    val relative = page - (this?.spreads?.origin ?: 0)
    val raw = EpubPageSpread.rawBookPageToSpread(relative, twoPage)
    val available = spreadCount()
    val count = if (available > raw) available else {
        Timber.tag(TAG_EPUB_PAGINATED_OPEN_DIAG).d("restore_wait_page_count rawPage=$page targetSpread=$raw currentPageCount=$available")
        withTimeoutOrNull(2_000L) { snapshotFlow { spreadCount() }.first { it > raw } } ?: spreadCount()
    }
    val total = this?.totalPageCount ?: 0
    val origin = this?.spreads?.origin ?: 0
    val spread = EpubPageSpread.normalizeSpreadIndex(raw, total - origin, twoPage)
        .coerceAtMost((count - 1).coerceAtLeast(0))
    Timber.tag(EpubSpreadBlinkTag).d(
        "open_restore rawBook=$page rawSpread=$raw spread=$spread spreadCount=$count totalBook=$total twoPage=$twoPage"
    )
    Timber.tag(TAG_EPUB_PAGINATED_OPEN_DIAG).d("restore_scroll page=$spread rawPage=$page pageCount=$count locator=$locator")
    return RestoreDestination(relative + origin, spread)
}
