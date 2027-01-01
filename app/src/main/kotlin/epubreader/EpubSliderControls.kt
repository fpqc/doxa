package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.EpubPageSpread
import io.github.fpqc.doxa.paginatedreader.PaginationProgress
import io.github.fpqc.doxa.paginatedreader.nativeVerticalProgressForCompatPage
import io.github.fpqc.doxa.readerSliderChromeColors
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.ReaderMotionPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Keep the moving pager and thumb out of the host's composition. A delayed vertical
 * seek survives finger-up, but its page numbers expire with the layout that issued it. */
@Composable
internal fun EpubSliderState.Bind(
    viewport: EpubViewport, jump: PaginatedJump, interactive: Boolean, overview: Boolean,
) {
    val mode = viewport.currentRenderMode
    val paired = viewport.isTwoPageSpread
    val layout = viewport.paginator
    DisposableEffect(viewport.layout, layout, mode, paired) {
        onDispose { leaveLayout() }
    }
    LaunchedEffect(
        viewport.layout, layout, mode, paired, interactive, overview,
        viewport.paginatedPagerState.currentPage, viewport.nativeVerticalCurrentPage, isScrubbing, jump.sliderTarget,
    ) {
        val step = when (mode) {
            RenderMode.VERTICAL_SCROLL -> (viewport.nativeVerticalCurrentPage + 1).coerceAtLeast(1)
            RenderMode.PAGINATED -> EpubPageSpread.bookPageToSpread(
                viewport.currentSpreadFirstBookPage(), viewport.totalBookPageCount(), paired,
            ) + 1
        }
        if (interactive) syncPage(step, jump.sliderTarget.takeIf { overview })
        else currentPage = step.toFloat()
    }
}

@Composable
internal fun BoxScope.EpubReaderPageSliderLayer(
    slider: EpubSliderState,
    jumps: EpubBookJumps,
    paginatedJump: PaginatedJump,
    search: EpubSearchSession,
    searchActions: EpubSearchActions,
    scope: CoroutineScope,
    takeViewport: () -> Unit,
    onOpenChapters: () -> Unit,
    overviewOpen: Boolean,
    isVisible: Boolean,
    progress: PaginationProgress?,
    rsvpPages: RsvpPages?,
    returnPage: Int?,
    historyReturn: ReaderLocator?,
    bookmarkPages: List<Int>,
    sliderBottomPadding: Dp,
    isPageInfoVisible: Boolean,
    pageInfoPosition: PageInfoPosition,
    pageInfoBarHeight: Dp,
    effectiveBg: Color,
    effectiveText: Color,
    motionPolicy: ReaderMotionPolicy,
) {
    val viewport = jumps.viewport
    val vertical = viewport.currentRenderMode == RenderMode.VERTICAL_SCROLL
    val total = viewport.totalBookPageCount()
    val paired = viewport.isTwoPageSpread
    val steps = if (vertical) viewport.nativeVerticalTotalPages else EpubPageSpread.spreadCount(total, paired)
    val gestures = rememberEbookGestureSettings()
    val colors = readerSliderChromeColors(effectiveBg, effectiveText, MaterialTheme.colorScheme.primary)
    // Keep space for a synced info row until the slider finishes exiting.
    val reserve = if (isPageInfoVisible && pageInfoPosition == PageInfoPosition.BOTTOM) pageInfoBarHeight else 0.dp
    val modifier = Modifier.align(Alignment.BottomCenter)
        .onSizeChanged { search.sliderHeightPx = it.height }
        .padding(bottom = sliderBottomPadding + reserve)
    if (rsvpPages != null) {
        val count = if (vertical) steps else rsvpPages.count
        EpubReaderPageSlider(
            showBookPageCount = true, onOpenChapters = onOpenChapters, isVisible = isVisible,
            totalPages = count, totalBookPageCount = count, isTwoPageSpread = false,
            sliderCurrentPage = if (vertical) slider.currentPage else (rsvpPages.page.coerceAtLeast(0) + 1).toFloat(),
            onScrub = {}, onScrubFinished = {}, onJumpToPage = {
                if (vertical) rsvpPages.goToProgress(nativeVerticalProgressForCompatPage(it - 1, count))
                else rsvpPages.goTo(it - 1)
            },
            modifier = modifier,
            activeColor = MaterialTheme.colorScheme.primary, inactiveColor = MaterialTheme.colorScheme.primary,
            contentColor = colors.contentColor, readerMotionPolicy = motionPolicy,
            previewIntervalMillis = gestures.value.previewMillis,
        )
        return
    }

    fun overview(spread: Int, preview: Boolean) {
        viewport.spreads().retarget(-1)
        takeViewport()
        val pager = viewport.paginatedPagerState
        if (preview) {
            val hint = slider.nextPreviewHint(spread, pager.pageCount)
            (viewport.paginator as? BookPaginator)?.prepareOverview(spread, paired, hint)
            if (!gestures.value.animateScrub) {
                pager.requestScrollToPage(spread)
                return
            }
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) { paginatedJump.redirectOverview(spread) }
    }

    fun record(step: Int, origin: ReaderLocator?) {
        viewport.sliderJumpTargetForPage(step)?.let { jumps.recordEpubJump(it, origin) }
    }

    fun verticalSeek(step: Int) {
        takeViewport()
        viewport.requestNativeVerticalProgressScroll(nativeVerticalProgressForCompatPage(step - 1, steps))
    }

    val marker: (Int) -> Unit = { page ->
        if (historyReturn != null && page == historyReturn.pageIndex) jumps.followJumpMarker(historyReturn)
        else searchActions.overviewJump(page)
    }
    EpubReaderPageSlider(
        progress = progress,
        returnPage = returnPage,
        returnImage = if (historyReturn != null) jumps.visit.historyVisit.preview(historyReturn)?.thumbnail
            else jumps.visit.overviewReturn?.thumbnail.takeIf { overviewOpen },
        onOverviewBookmark = marker.takeIf { overviewOpen || returnPage != null },
        overviewOpen = overviewOpen,
        bookmarkPages = if (vertical) emptyList() else bookmarkPages,
        showBookPageCount = progress != null || (if (vertical) steps else total) > 0,
        onOpenChapters = onOpenChapters,
        isVisible = isVisible,
        totalPages = steps,
        sliderCurrentPage = slider.currentPage,
        isTwoPageSpread = paired,
        totalBookPageCount = total,
        onScrub = { value ->
            val step = value.roundToInt()
            if (overviewOpen) {
                if (slider.preview(step)) overview(step - 1, preview = true)
            } else {
                slider.scrub(scope, step, viewport::currentEpubJumpLocator) { page, origin ->
                    record(page, origin)
                    if (vertical) verticalSeek(page) else {
                        viewport.spreads().retarget(-1)
                        takeViewport()
                        scope.launch { viewport.paginatedPagerState.scrollToPage(page - 1) }
                    }
                }
            }
        },
        onJumpToPage = { step ->
            if (overviewOpen) {
                slider.currentPage = step.toFloat()
                overview(step - 1, preview = false)
            } else scope.launch {
                slider.cancelPendingJump()
                record(step, viewport.currentEpubJumpLocator())
                slider.currentPage = step.toFloat()
                if (vertical) verticalSeek(step) else {
                    val page = EpubPageSpread.spreadToBookPage(step - 1, viewport.totalBookPageCount(), paired)
                    val point = (viewport.paginator as? BookPaginator)?.getLocatorForPage(page)
                    takeViewport()
                    viewport.scrollPaginatedToJumpPage(page, point)
                }
            }
        },
        onScrubFinished = slider::finishScrub,
        modifier = modifier,
        activeColor = MaterialTheme.colorScheme.primary,
        inactiveColor = MaterialTheme.colorScheme.primary,
        contentColor = colors.contentColor,
        readerMotionPolicy = motionPolicy,
        previewIntervalMillis = gestures.value.previewMillis,
    )

    if (isVisible && !overviewOpen && slider.isScrubbing) {
        PageScrubbingAnimation(
            currentPage = slider.scrubStep ?: slider.currentPage.roundToInt(),
            totalPages = steps,
        )
    }
}
