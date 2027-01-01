package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.ReadingSpreads
import io.github.fpqc.doxa.paginatedreader.locatorForPersistence
import io.github.fpqc.doxa.shared.ReaderLocator as SharedReaderLocator
import timber.log.Timber

private const val TAG_STABLE_PAGE_NAV = "StablePageNav"

/** Translate between visible spreads, physical pages and source locations at dispatch time.
 * A layout can grow while a navigation request is waiting for the target. */
internal class EpubViewport(
    state: EpubRenderState,
    val verticalScrollRequests: EpubReaderVerticalScrollRequests,
    val paginatedPagerState: PagerState,
    private val paginatedJump: PaginatedJump,
    private val canonicalSpreads: ReadingSpreads,
    val isTwoPageSpread: Boolean,
    section: MutableState<Pair<Int, SourcePoint>?>,
) {
    val layout = state.layoutSession
    val paginator by layout.paginatorState
    val currentRenderMode by state.currentRenderModeState
    var showBars by state.showBarsState
    val nativeVerticalTotalPages by state.nativeVerticalTotalPagesState
    private val nativeVerticalLocation by state.nativeVerticalLocationState
    val nativeVerticalPercent get() = nativeVerticalLocation?.progressPercent
    val nativeVerticalProgress by state.nativeVerticalProgressState
    val nativeVerticalCurrentPage by state.nativeVerticalCurrentPageState
    private var lastKnownLocator by state.lastKnownLocatorState
    var currentChapterIndex by state.currentChapterIndexState
        private set
    private var paginatedExplicitNavigationEpoch by state.paginatedExplicitNavigationEpochState
    private var paginatedExplicitNavigationAnchor by state.paginatedExplicitNavigationAnchorState

    suspend fun jumpInOverview(page: Int) {
        spreads().retarget((paginator as? BookPaginator)?.findChapterIndexForPage(page) ?: -1)
        paginatedJump.toSpread(bookPageToSpread(page))
    }

    fun overviewPosition(spread: Int): OverviewPagePosition? {
        val book = paginator as? BookPaginator ?: return null
        val page = spreadToBookPage(spread)
        val chapter = book.findChapterIndexForPage(page) ?: return null
        return OverviewPagePosition(chapter, page - (book.chapterStartPageIndices[chapter] ?: return null))
    }

    fun spreads() = (paginator as? BookPaginator)?.spreads ?: canonicalSpreads
    fun totalBookPageCount(): Int = (paginator as? BookPaginator)?.totalPageCount ?: 0
    fun spreadToBookPage(spreadIndex: Int): Int =
        spreads().spreadToBookPage(spreadIndex, totalBookPageCount(), isTwoPageSpread)
    fun bookPageToSpread(bookPage: Int): Int =
        spreads().bookPageToSpread(bookPage, totalBookPageCount(), isTwoPageSpread)
    fun currentSpreadFirstBookPage(): Int = spreadToBookPage(paginatedPagerState.currentPage)

    fun verticalBookmarkPage() = nativeVerticalLocation?.compatPageIndex ?: nativeVerticalCurrentPage

    fun currentNativeVerticalLocator(): Locator? {
        val bookPaginator = paginator as? BookPaginator
        val pageChapterIndex = bookPaginator?.findChapterIndexForPage(nativeVerticalCurrentPage)
        return nativeVerticalLocation?.locatorForPersistence()
            ?: lastKnownLocator?.takeIf { pageChapterIndex == null || it.chapterIndex == pageChapterIndex }
            ?: bookPaginator?.getLocatorForPage(nativeVerticalCurrentPage)
    }

    fun scrollToVerticalStart(chapter: Int, page: Int?) {
        if (page == null) {
            requestNativeVerticalLocatorScroll(Locator(chapter, 0, 0), fallbackChapterIndex = chapter)
            return
        }
        // A locator may point into a block that has not been materialised yet.
        verticalScrollRequests.nativeVerticalLocatorScrollRequest = null
        verticalScrollRequests.nativeVerticalScrollRequest = page
        currentChapterIndex = chapter
    }

    fun verticalChapter() = currentNativeVerticalLocator()?.chapterIndex ?: currentChapterIndex

    var sectionJump by section
    fun requestNativeVerticalLocatorScroll(
        locator: Locator?,
        fallbackPage: Int? = null,
        fallbackChapterIndex: Int? = locator?.chapterIndex,
        keepVisible: Boolean = false
    ) {
        sectionJump = null
        if (locator != null) {
            verticalScrollRequests.nativeVerticalScrollRequest = null
            verticalScrollRequests.nativeVerticalProgressScrollRequest = null
            verticalScrollRequests.nativeVerticalLocatorScrollRequest = locator
            verticalScrollRequests.nativeVerticalLocatorScrollRequestId += 1L
            verticalScrollRequests.nativeVerticalLocatorScrollKeepVisible = keepVisible
            lastKnownLocator = locator
            currentChapterIndex = locator.chapterIndex
        } else if (fallbackPage != null) {
            verticalScrollRequests.nativeVerticalScrollRequest = fallbackPage
            verticalScrollRequests.nativeVerticalLocatorScrollKeepVisible = false
            fallbackChapterIndex?.let { currentChapterIndex = it }
        }
    }

    fun requestNativeVerticalProgressScroll(progressPercent: Float) {
        verticalScrollRequests.nativeVerticalProgressScrollRequest = progressPercent.coerceIn(0f, 100f)
        verticalScrollRequests.nativeVerticalProgressScrollRequestId += 1L
    }


    private fun jumpPages(): EpubJumpPages {
        val book = paginator as? BookPaginator
        return EpubJumpPages(
            pageCount = book?.totalPageCount ?: 0,
            locatorForPage = { book?.getLocatorForPage(it) },
            chapterForPage = { book?.findChapterIndexForPage(it) }
        )
    }

    fun currentEpubJumpLocator(): SharedReaderLocator? {
        return when (currentRenderMode) {
            RenderMode.VERTICAL_SCROLL -> {
                val pageIndex = nativeVerticalLocation?.compatPageIndex ?: nativeVerticalCurrentPage.takeIf { it >= 0 }
                val locator = currentNativeVerticalLocator()
                locator?.toEpubJumpLocator(pageIndex = pageIndex)
            }
            RenderMode.PAGINATED -> {
                jumpPages().origin(
                    currentPageIndex = currentSpreadFirstBookPage(),
                    settledPageIndex = spreadToBookPage(paginatedPagerState.settledPage),
                    isScrollInProgress = paginatedPagerState.isScrollInProgress,
                    fallbackLocator = lastKnownLocator
                )
            }
        }
    }

    fun paginatedJumpLocatorForPage(
        pageIndex: Int,
        targetLocator: Locator? = null,
        fallbackChapterIndex: Int? = null,
        allowPageFallback: Boolean = false
    ): SharedReaderLocator? {
        return jumpPages().target(pageIndex, targetLocator, fallbackChapterIndex, allowPageFallback)
    }

    fun sliderJumpTargetForPage(page: Int): SharedReaderLocator? = when {
        currentRenderMode == RenderMode.VERTICAL_SCROLL -> jumpPages().nativeStep(page)
        else -> jumpPages().spreadStep(page, isTwoPageSpread)
    }

    /** Scrolls the pager to [pageIndex]; false when the paginator has no pages to land on yet. */
    suspend fun scrollPaginatedToJumpPage(
        pageIndex: Int,
        targetLocator: Locator? = null,
        fallbackToChapterStart: Boolean = false
    ): Boolean {
        if (totalBookPageCount() <= 0) return false
        sectionJump = null
        val targetPageIndex = pageIndex.coerceIn(0, totalBookPageCount() - 1)
        val bookPaginator = paginator as? BookPaginator
        val resolvedLocator = targetLocator
            ?: bookPaginator?.getLocatorForPage(targetPageIndex)
            ?: if (fallbackToChapterStart) {
                bookPaginator
                    ?.findChapterIndexForPage(targetPageIndex)
                    ?.let { Locator(chapterIndex = it, blockIndex = 0, charOffset = 0) }
            } else {
                null
            }

        if (resolvedLocator != null) {
            lastKnownLocator = resolvedLocator
        }
        val navigationEpoch = System.currentTimeMillis()
        paginatedExplicitNavigationEpoch = navigationEpoch
        paginatedExplicitNavigationAnchor = resolvedLocator
        Timber.tag(TAG_STABLE_PAGE_NAV).d(
            "external_scroll_request requestedPage=$pageIndex targetPage=$targetPageIndex anchor=$resolvedLocator fallbackToChapterStart=$fallbackToChapterStart pageCount=${paginatedPagerState.pageCount} epoch=$navigationEpoch"
        )
        spreads().retarget(bookPaginator?.findChapterIndexForPage(targetPageIndex) ?: -1)
        bookPaginator?.onUserScrolledTo(targetPageIndex)
        val spread = bookPageToSpread(targetPageIndex)
        paginatedJump.toSpread(spread)
        Timber.tag(TAG_STABLE_PAGE_NAV).d(
            "external_scroll_complete targetPage=$targetPageIndex currentPage=${paginatedPagerState.currentPage} anchor=$resolvedLocator epoch=$navigationEpoch"
        )
        return true
    }

    suspend fun land(
        request: EpubViewportMoves.Request,
        mode: RenderMode, chapter: Int?, page: Int?, point: Locator?, chapterStart: Boolean = false,
    ): Boolean = request.resolve {
        when (mode) {
            RenderMode.PAGINATED -> page != null && scrollPaginatedToJumpPage(page, point, chapterStart)
            RenderMode.VERTICAL_SCROLL -> {
                requestNativeVerticalLocatorScroll(point, page, chapter)
                true
            }
        }
    }
}
