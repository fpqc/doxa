package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.EpubSpreadBlinkTag
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import timber.log.Timber

/** One observer per layout. Turns update memory immediately and replace only the delayed write. */
internal class EpubPageTracking(
    private val viewport: EpubViewport,
    private val position: EpubBookPosition,
    private val navigation: EpubReaderNavigationState,
) {
    private val layout = viewport.layout
    private val pager = viewport.paginatedPagerState

    @Composable
    fun Track(initialChapter: Int?) {
        if (viewport.currentRenderMode != RenderMode.PAGINATED) return
        val book = layout.paginator as? BookPaginator ?: return
        if (!layout.initialized) {
            LaunchedEffect(layout, book, pager, viewport.isTwoPageSpread) {
                restore(book, initialChapter)
            }
        } else if (!navigation.isPaginatedReconfigurationRestoring) {
            LaunchedEffect(layout, book, pager, viewport.isTwoPageSpread) {
                // Reading the count as a predicate lets refinement elsewhere proceed without
                // restarting the autosave delay or recomposing the reader on each turn.
                snapshotFlow { pager.currentPage.takeIf { it in 0 until pager.pageCount } }
                    .collectLatest { spread ->
                        if (spread == null || !active(book)) return@collectLatest
                        position.observePage(layout, book, viewport.spreadToBookPage(spread))
                        delay(1500L)
                        if (spread == pager.currentPage && active(book)) saveCurrent()
                    }
            }
        }
    }

    private fun active(book: BookPaginator) =
        layout.paginator === book && viewport.currentRenderMode == RenderMode.PAGINATED &&
            canTurnPaginatedPage(layout.initialized, navigation.isPaginatedReconfigurationRestoring)

    fun saveCurrent(): Boolean {
        val spread = pager.currentPage
        val count = pager.pageCount
        val book = layout.paginator as? BookPaginator ?: return false
        if (!shouldSavePaginatedOpenPosition(
                viewport.currentRenderMode == RenderMode.PAGINATED, true, layout.initialized,
                navigation.isPaginatedReconfigurationRestoring, count, spread,
            )) return false
        return position.savePage(
            layout, viewport.spreadToBookPage(spread),
            lastSpread = spread == count - 1 && !book.preparingPageCounts,
        )
    }

    private suspend fun restore(book: BookPaginator, initialChapter: Int?) {
        val target = layout.landing.destination(book.layoutSources, position.locator.value) ?: return
        val destination = book.resolveRestoreDestination(
            currentLocator = { target.locator },
            switchChapter = { navigation.chapterToLoadOnSwitch },
            initialChapter = initialChapter,
            twoPage = viewport.isTwoPageSpread,
            spreadCount = { pager.pageCount },
        )
        delay(16)
        if (!target.current || layout.paginator !== book) return
        book.onUserScrolledTo(destination.bookPage)
        pager.scrollToPage(destination.spread)

        delay(100)
        if (!target.current || layout.paginator !== book) return
        val head = book.getLocatorForPage(viewport.currentSpreadFirstBookPage())
        if (!layout.finishRestore(target, head, position)) return
        navigation.chapterToLoadOnSwitch = null
        Timber.tag(EpubSpreadBlinkTag).d(
            "open_veil_off spread=${pager.currentPage} spreadCount=${pager.pageCount} twoPage=${viewport.isTwoPageSpread}"
        )
        Timber.tag(TAG_EPUB_PAGINATED_OPEN_DIAG).d(
            "restore_complete currentPage=${pager.currentPage} pageCount=${pager.pageCount}"
        )
    }
}
