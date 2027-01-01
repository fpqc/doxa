package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.SoftwareKeyboardController
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.shared.search.SharedLibrarySearchDeepLink

/** Bind the book's search session to the current viewport. All exits share the same
 * focus and return policy, whether initiated by Back or by an on-screen control. */
internal class EpubSearchActions(
    private val search: EpubSearchSession,
    private val jumps: EpubBookJumps,
    private val keyboardController: SoftwareKeyboardController?,
    private val focusManager: FocusManager,
) {
    private val viewport = jumps.viewport
    private val visit = jumps.visit
    private val navigation = jumps.navigation
    private val paginatedPagerState = viewport.paginatedPagerState
    private val searchState = search.state
    private val paginator get() = viewport.paginator
    private val isNativeVerticalMode get() = viewport.currentRenderMode == RenderMode.VERTICAL_SCROLL

    fun visiblePage(): Int = if (isNativeVerticalMode) viewport.nativeVerticalCurrentPage
        else viewport.spreadToBookPage(paginatedPagerState.settledPage)

    fun overviewJump(page: Int) {
        search.interrupt()
        jumps.overviewJump(page)
    }

    fun selectSpread(spread: Int) {
        keyboardController?.hide()
        focusManager.clearFocus()
        search.enterPreview(
            spread = spread,
            move = paginatedPagerState.isScrollInProgress || paginatedPagerState.settledPage != spread,
            scroll = { viewport.paginatedJump.toSpread(it) },
            canRead = { viewport.showBars && paginatedPagerState.currentPage == spread },
            hideBars = { viewport.showBars = false },
        )
    }

    fun collapse() = leave(collapse = true)

    fun open() {
        search.open(viewport.currentEpubJumpLocator(), visit.visiblePageReturn)
        viewport.showBars = true
        navigation.showFormatAdjustmentBars = false
    }

    private fun finishSearchJump() {
        search.close()
        keyboardController?.hide()
        focusManager.clearFocus()
        viewport.showBars = true
    }

    fun leave(collapse: Boolean) {
        keyboardController?.hide()
        focusManager.clearFocus()
        val origin = search.origin
        val moved = viewport.currentRenderMode != RenderMode.PAGINATED || origin?.pageIndex?.let {
            paginatedPagerState.isScrollInProgress || viewport.bookPageToSpread(it) != paginatedPagerState.currentPage
        } ?: search.previewed
        val action = search.leave(collapse, moved) { jumps.navigateToEpubJumpLocator(it, keepOverview = true) }
        if (action == EpubSearchSession.Exit.CLOSE) viewport.showBars = true
    }

    fun done(index: Int) = search.keep(
        index, visit.useSliderReturn,
        position = { viewport.overviewPosition(paginatedPagerState.currentPage) },
        current = viewport::currentEpubJumpLocator,
        saveSlider = visit::setSliderJumpOrigin,
        record = jumps::recordEpubJump,
    ) {
        finishSearchJump()
    }

    fun preview(index: Int) {
        val hit = search.select(index) ?: return
        val book = paginator as? BookPaginator ?: return
        search.previewNative(hit, book, vertical = isNativeVerticalMode, moves = navigation.moves) { page, locator ->
            val spread = viewport.bookPageToSpread(page)
            if (viewport.spreads().origin != 0 || paginatedPagerState.currentPage != spread || paginatedPagerState.isScrollInProgress) {
                navigation.navigatingToPosition {
                    viewport.scrollPaginatedToJumpPage(page, locator)
                }
            }
        }
    }

    @Composable
    fun Bind(
        bookId: String, initialChapter: Int?, searchOpenId: Long,
        librarySearch: SharedLibrarySearchDeepLink?, quoteMigration: EpubQuoteMigration,
        consume: (Long, SharedLibrarySearchDeepLink) -> Boolean,
    ) {
        val isPagerInitialized = viewport.layout.initialized
        LaunchedEffect(paginator, viewport.isTwoPageSpread, navigation.isPaginatedReconfigurationRestoring) {
            val layout = (paginator as? BookPaginator)?.layoutSources
            if (layout != null && !navigation.isPaginatedReconfigurationRestoring) search.refresh(layout)
            if (!navigation.isPaginatedReconfigurationRestoring && paginator != null &&
                viewport.currentRenderMode == RenderMode.PAGINATED && searchState.isSearchActive && !search.atOrigin && !search.dragged &&
                searchState.currentSearchResultIndex >= 0) {
                preview(searchState.currentSearchResultIndex)
            }
        }

        LaunchedEffect(search, paginator, isPagerInitialized, isNativeVerticalMode, librarySearch) {
            if (librarySearch == null && paginator is BookPaginator && (isNativeVerticalMode || isPagerInitialized)) {
                if (search.restoreSearch(bookId)) viewport.showBars = true
            }
        }
        LaunchedEffect(search, searchOpenId, librarySearch, paginator) {
            val deepLink = librarySearch ?: return@LaunchedEffect
            deepLink.enterEpubSearch(
                searchOpenId, initialChapter, paginator as? BookPaginator,
                restore = quoteMigration::restore,
                consume = consume,
            ) { back ->
                if (back != null) jumps.recordEpubJump(jumps.chapterStartJumpLocator(back.chapter), currentLocator = back.origin)
                search.openLibrarySearch(deepLink, viewport.currentEpubJumpLocator(), visit.visiblePageReturn)
                viewport.showBars = true
            }
        }
        LaunchedEffect(search, search.pendingPreview, paginator) {
            if (paginator is BookPaginator) search.pendingPreview?.let { preview(it) }
        }
    }
}
