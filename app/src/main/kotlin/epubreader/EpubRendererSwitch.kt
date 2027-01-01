package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import io.github.fpqc.doxa.ReaderAutoScrollSession
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.NativeVerticalLocation

/** Commit only the last choice for this composition. Leaving a pager and immediately
 * returning before its disposal would clear the layout without reattaching the pager. */
@Composable
internal fun EpubRenderState.ApplyRendererSwitch(
    viewport: EpubViewport, navigation: EpubReaderNavigationState, scroll: ReaderAutoScrollSession,
    exit: EpubReaderExit, changed: (RenderMode) -> Unit,
) {
    if (layoutSession.requestedMode != null) SideEffect {
        switchRenderer(viewport, navigation, scroll, exit)?.let(changed)
    }
}

internal fun EpubRenderState.switchRenderer(
    viewport: EpubViewport,
    navigation: EpubReaderNavigationState,
    scroll: ReaderAutoScrollSession,
    exit: EpubReaderExit,
): RenderMode? {
    val mode = layoutSession.requestedMode ?: return null
    layoutSession.requestedMode = null
    if (exit.started || currentRenderModeState.value == mode) return null
    navigation.moves.cancel()
    scroll.stop()
    val requests = viewport.verticalScrollRequests
    val previous = lastKnownLocatorState.value
    val chapter = currentChapterIndexState.value
    when (mode) {
        RenderMode.PAGINATED -> {
            val locator = requests.nativeEntry?.position ?: viewport.currentNativeVerticalLocator() ?: previous
            layoutSession.leave(locator, enteringPager = true)
            lastKnownLocatorState.value = locator
            navigation.chapterToLoadOnSwitch = locator?.chapterIndex ?: chapter
        }
        RenderMode.VERTICAL_SCROLL -> {
            // A pager being restored can still report page zero. Prefer its captured anchor.
            val restored = canTurnPaginatedPage(layoutSession.initialized, navigation.isPaginatedReconfigurationRestoring)
            val book = if (restored) layoutSession.paginator as? BookPaginator else null
            val page = viewport.currentSpreadFirstBookPage()
            val locator = if (restored) book?.getLocatorForPage(page) else navigation.paginatedReconfigurationAnchor ?: previous
            val target = locator?.chapterIndex ?: book?.findChapterIndexForPage(page) ?: previous?.chapterIndex ?: chapter
            val entry = requests.prepareNativeEntry(target, locator, previous)
            lastKnownLocatorState.value = entry
            layoutSession.leave(entry)
        }
    }
    currentRenderModeState.value = mode
    return mode
}

/** Native flow consumes initialLocator once. A page from another layout would override it. */
internal fun EpubReaderVerticalScrollRequests.prepareNativeEntry(
    chapter: Int,
    live: Locator?,
    previous: Locator?,
): Locator {
    nativeVerticalScrollRequest = null
    nativeVerticalLocatorScrollRequest = null
    nativeVerticalLocatorScrollKeepVisible = false
    nativeVerticalProgressScrollRequest = null
    nativeVerticalScrollDeltaRequest = null
    val position = live?.takeIf { it.chapterIndex == chapter }
        ?: previous?.takeIf { it.chapterIndex == chapter }
        ?: Locator(chapter, 0, 0)
    nativeEntry = NativeEntry(position)
    return position
}

/** Reflow may put earlier characters on the same line. Preserve the requested
 * character only while the initial viewport remains stationary. */
internal class NativeEntry(val position: Locator) {
    private var firstItem: Int? = null
    private var firstOffset = 0

    fun unchanged(item: Int, offset: Int): Boolean {
        if (firstItem == null) {
            firstItem = item
            firstOffset = offset
        }
        return item == firstItem && offset == firstOffset
    }
}

internal fun EpubReaderVerticalScrollRequests.observeNativeViewport(location: NativeVerticalLocation) {
    val entry = nativeEntry ?: return
    if (!entry.unchanged(location.firstVisibleItemIndex, location.firstVisibleItemScrollOffset)) {
        nativeEntry = null
    }
}
