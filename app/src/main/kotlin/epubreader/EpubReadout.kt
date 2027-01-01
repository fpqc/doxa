package io.github.fpqc.doxa.epubreader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.epub.EpubChapter
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.nativeVerticalChapterPageInfo
import io.github.fpqc.doxa.shared.ReaderPageInfoCornerClearance
import io.github.fpqc.doxa.shared.ui.SharedReaderPageInfoBarSidePadding
import io.github.fpqc.doxa.shared.ui.sharedMobileEpubPageInfoBarContentHeight
import io.github.fpqc.doxa.shared.ui.sharedMobileEpubPageInfoCornerClearance

/** Tap choices are independent. Only the paper readout resets when its visibility policy changes. */
@Composable
internal fun rememberEpubReadout(bookId: String, mode: PageInfoMode, cornerBottom: Dp): EpubReadout {
    val vertical = rememberSaveable(bookId) { mutableStateOf(false) }
    val paper = rememberSaveable(bookId, mode) { mutableStateOf(SpreadDisplay.CHAPTER) }
    val height = sharedMobileEpubPageInfoBarContentHeight() + cornerBottom.coerceAtMost(8.dp)
    val corners = sharedMobileEpubPageInfoCornerClearance()
    return remember(mode, height, corners, vertical, paper) {
        EpubReadout(mode, height, corners, vertical, paper)
    }
}

internal class EpubReadout(
    private val mode: PageInfoMode,
    val height: Dp,
    corners: ReaderPageInfoCornerClearance,
    vertical: MutableState<Boolean>,
    paper: MutableState<SpreadDisplay>,
) {
    var showingBookPages by vertical
        private set
    var spreadDisplay by paper
        private set
    val start = SharedReaderPageInfoBarSidePadding + corners.start
    val end = SharedReaderPageInfoBarSidePadding + corners.end

    fun toggleVertical() { showingBookPages = !showingBookPages }
    fun advance() { spreadDisplay = spreadDisplay.next() }
    fun visible(showBars: Boolean) = shouldShowEpubPageInfoBar(mode, showBars)

    fun captionCenter(searchPreview: Boolean, searchActive: Boolean): Dp = when {
        searchPreview -> 44.dp
        !searchActive && (spreadDisplay == SpreadDisplay.HIDDEN || !visible(true)) -> 24.dp
        else -> 0.dp
    }
}

@Composable
internal fun EpubReadout.Spread(
    book: BookPaginator?, spread: Int, textMargin: Dp, isTwoPageSpread: Boolean, activeSection: ReaderSection?,
    bookProgress: EpubBookProgress, landing: SourceLanding, slider: EpubSliderState, pager: PagerState,
    showBars: Boolean, position: PageInfoPosition, effectiveText: Color, effectiveBg: Color,
    activeTextureModifier: Modifier,
) {
    if (book == null) return
    Box(
        modifier = Modifier.fillMaxWidth().height(height)
            .background(effectiveBg).then(activeTextureModifier)
            .then(if (!showBars) {
                Modifier.cycleSpreadDisplay(spreadDisplay) { advance() }
            } else Modifier)
            .padding(
                start = maxOf(textMargin, start),
                end = maxOf(textMargin, end),
            ),
        contentAlignment = if (position == PageInfoPosition.TOP)
            Alignment.TopCenter else Alignment.BottomCenter,
    ) {
        val ink = effectiveText.copy(alpha = 0.8f)
        if (spreadDisplay != SpreadDisplay.HIDDEN) {
            EpubSpreadReadout(
                book, spread, isTwoPageSpread, activeSection, bookProgress,
                landing, !slider.followingPreview && pager.settledPage == spread, ink, spreadDisplay,
            )
        }
    }
}

internal fun chapterOffset(chapter: Int, visible: Locator?, previous: Locator?): Int? =
    visible?.takeIf { it.chapterIndex == chapter }?.charOffset
        ?: previous?.takeIf { it.chapterIndex == chapter }?.charOffset

@Composable
private fun EpubRenderState.verticalChapterLabel(chapters: List<EpubChapter>, progress: EpubBookProgress): String {
    val current = currentChapterIndexState.value
    val title = footerChapterTitle(chapters.getOrNull(current)?.title, current)
    if (currentRenderModeState.value != RenderMode.VERTICAL_SCROLL) return title
    val location = nativeVerticalLocationState.value
    val count = location?.chapterPageInfo ?: run {
        val book = layoutSession.paginator as? BookPaginator
        val previous = lastKnownLocatorState.value
        val chapter = location?.chapterIndex ?: location?.locator?.chapterIndex ?: previous?.chapterIndex ?: current
        nativeVerticalChapterPageInfo(
            chapterCharOffset = chapterOffset(chapter, location?.locator, previous),
            chapterLengthChars = progress.length(chapter).toInt(),
            chapterPageCount = book?.chapterPageCounts?.get(chapter),
            compatPageIndex = nativeVerticalCurrentPageState.value,
            chapterStartPageIndex = book?.chapterStartPageIndices?.get(chapter),
        )
    }
    return if (count == null) title else "$title (${count.currentPage}/${count.totalPages})"
}

@Composable
internal fun BoxScope.VerticalReadout(
    readout: EpubReadout, state: EpubRenderState, viewport: EpubViewport, chapters: List<EpubChapter>,
    activeSection: ReaderSection?, bookProgress: EpubBookProgress, position: PageInfoPosition,
    topBarVisible: Boolean, tabs: Boolean, bottomChromePadding: Dp, reduceMotion: Boolean,
    effectiveText: Color, effectiveBg: Color, isDarkTheme: Boolean, activeTextureModifier: Modifier,
) {
    val showBars by state.showBarsState
    val vertical = state.currentRenderModeState.value == RenderMode.VERTICAL_SCROLL
    val infoBarBgColor = remember(effectiveBg, isDarkTheme) {
        val overlayAlpha = if (isDarkTheme) 0.08f else 0.06f
        val overlayColor = if (isDarkTheme) Color.White else Color.Black
        val outR = overlayColor.red * overlayAlpha + effectiveBg.red * (1 - overlayAlpha)
        val outG = overlayColor.green * overlayAlpha + effectiveBg.green * (1 - overlayAlpha)
        val outB = overlayColor.blue * overlayAlpha + effectiveBg.blue * (1 - overlayAlpha)
        Color(outR, outG, outB)
    }

    val pageInfoChromeTopPadding = epubPageInfoTopPadding(
        position, topBarVisible, tabs,
    )
    val pageInfoChromeBottomPadding =
        if (position == PageInfoPosition.BOTTOM && showBars) {
            bottomChromePadding
        } else {
            0.dp
        }

    // Page Info Bar (Vertical)
    AnimatedVisibility(
        visible = vertical && readout.visible(showBars),
        enter = if (reduceMotion) {
            androidx.compose.animation.EnterTransition.None
        } else {
            fadeIn(animationSpec = tween(200))
        },
        exit = if (reduceMotion) {
            androidx.compose.animation.ExitTransition.None
        } else {
            fadeOut(animationSpec = tween(200))
        },
        modifier = Modifier
            .align(if (position == PageInfoPosition.TOP) Alignment.TopCenter else Alignment.BottomCenter)
            .padding(top = pageInfoChromeTopPadding, bottom = pageInfoChromeBottomPadding)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(readout.height)
                .background(infoBarBgColor)
                .then(activeTextureModifier)
                // Keep both edge labels inside the system insets and rounded corners.
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
                )
                // Plus the measured corner radius: safeDrawing covers
                // bars/cutouts/waterfall, never the rounded corners, which
                // on a bezel-less phone in portrait has no inset at all.
                // Per side: the corner radii and the system insets
                // both differ per edge, so a single symmetric value
                // would sit the labels off-centre.
                .padding(
                    start = readout.start,
                    end = readout.end
                ),
            contentAlignment = Alignment.Center
        ) {
            val page by state.nativeVerticalCurrentPageState
            val total by state.nativeVerticalTotalPagesState
            val progress by state.nativeVerticalProgressState
            val progressText = state.layoutSession.landing.percentage(
                viewport.currentNativeVerticalLocator(), progress >= 100f
            ) ?: if (bookProgress.total > 0 && total > 0) {
                "%.1f%%".format(progress.coerceIn(0f, 100f))
            } else null

            val pageText = when {
                !readout.showingBookPages -> activeSection?.let {
                    it.label(listOf(viewport.sectionJump?.first ?: page.coerceIn(it.pages)))
                } ?: state.verticalChapterLabel(chapters, bookProgress)
                vertical && total > 0 -> stringResource(R.string.epub_book_pages, (page + 1).toString(), total)
                else -> "—"
            }
            EpubPageInfoRow(pageText, progressText, effectiveText.copy(alpha = 0.8f), readout.showingBookPages) {
                readout.toggleVertical()
            }
        }
    }
}
