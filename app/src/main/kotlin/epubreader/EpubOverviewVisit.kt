package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import kotlinx.coroutines.flow.first

/** The source origin survives a reflow. Its preview and page coordinates belong to one layout. */
internal class EpubOverviewVisit(
    private val viewport: EpubViewport,
    private val paginatedPagerState: PagerState,
    private val overviewLayout: Any,
    origin: MutableState<EpubOverviewOrigin?>,
    val historyVisit: EpubReturnVisit,
    val verticalPreview: EpubOverviewReturn?,
    val useSliderReturn: Boolean,
    visible: androidx.compose.runtime.State<EpubOverviewReturn?>,
) {
    private val paginator get() = viewport.paginator
    private var visitOrigin by origin
    val overviewReturn get() = visitOrigin?.marker
    val visiblePageReturn by visible

    fun setSliderJumpOrigin(origin: EpubOverviewReturn, searchAnchor: Locator? = null) {
        historyVisit.dismiss()
        visitOrigin = origin.jumpOrigin(overviewLayout, searchAnchor)
    }

    fun jumpPreview(page: Int): EpubOverviewReturn? {
        if (!useSliderReturn) return verticalPreview?.takeIf { it.position.offset == page }
        val position = viewport.overviewPosition(viewport.bookPageToSpread(page))
        return visiblePageReturn?.takeIf { it.position == position }
            ?: overviewReturn?.takeIf { it.position == position }
    }

    @Composable
    fun returnPage(pageOverviewOpen: Boolean, searching: Boolean, footerReady: Boolean): Int? {
        LaunchedEffect(pageOverviewOpen, visitOrigin, searching, overviewLayout, paginatedPagerState, footerReady) {
            if (searching) return@LaunchedEffect
            if (!pageOverviewOpen) {
                // Accepting a page ends this visit. Full-screen search previews retain
                // their own origin in EpubSearchSession until the reader turns a page.
                visitOrigin = null
            } else if (footerReady && visitOrigin == null) {
                val origin = snapshotFlow {
                    visiblePageReturn?.takeIf {
                        !paginatedPagerState.isScrollInProgress && paginatedPagerState.currentPage == paginatedPagerState.settledPage
                    }
                }.first { it != null } ?: return@LaunchedEffect
                val page = viewport.spreadToBookPage(paginatedPagerState.settledPage)
                visitOrigin = EpubOverviewOrigin(origin, overviewLayout, (paginator as? BookPaginator)?.getLocatorForPage(page))
            }
        }
        return visitOrigin?.takeIf { footerReady }?.let { origin ->
            if (origin.needsResolution(overviewLayout)) {
                androidx.compose.runtime.key(origin, overviewLayout) {
                    produceState<Int?>(null) {
                        value = origin.resolve(paginator as? BookPaginator)
                    }.value
                }
            } else {
                val position = origin.marker.position
                (paginator as? BookPaginator)?.chapterStartPageIndices?.get(position.chapter)?.plus(position.offset)
            }
        }
    }
}

@Composable
internal fun rememberEpubOverviewVisit(
    bookId: String, viewport: EpubViewport, pager: PagerState,
    spread: Boolean, initialized: Boolean, verticalPage: Int?,
): EpubOverviewVisit {
    val layout = remember(viewport.paginator, spread) { Any() }
    val origin = remember(bookId) { mutableStateOf<EpubOverviewOrigin?>(null) }
    val paged = viewport.currentRenderMode == RenderMode.PAGINATED
    val history = remember(bookId, layout, paged) { EpubReturnVisit() }
    val vertical = remember(bookId, layout, verticalPage) {
        verticalPage?.let { EpubOverviewReturn(OverviewPagePosition(0, it)) }
    }
    // Only thumbnail and jump consumers subscribe to the pager settling.
    val visible = remember(bookId, layout, pager, paged, initialized) {
        val position = derivedStateOf {
            if (paged && initialized) viewport.overviewPosition(pager.settledPage) else null
        }
        derivedStateOf { position.value?.let(::EpubOverviewReturn) }
    }
    return EpubOverviewVisit(viewport, pager, layout, origin, history, vertical, paged, visible)
}
