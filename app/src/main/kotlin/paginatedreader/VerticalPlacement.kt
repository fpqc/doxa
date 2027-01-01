package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.TextLayoutResult
import kotlinx.coroutines.flow.first
import kotlin.math.abs

/** Chapter contents are fixed for one request. Lazy indices and screen coordinates are not. */
internal class VerticalDestination private constructor(
    val locator: Locator,
    val key: String,
    val textBlock: TextContentBlock?,
    private var index: Int,
) {
    fun isVisibleIn(visibleItems: List<LazyListItemInfo>): Boolean =
        visibleItems.any { it.key == key }

    fun indexIn(items: List<NativeVerticalFlowItem>): Int {
        if (items.getOrNull(index)?.key != key) index = items.indexOfFirst { it.key == key }
        return index
    }

    companion object {
        fun resolve(
            items: List<NativeVerticalFlowItem>,
            chapters: List<NativeVerticalFlowChapter>,
            locator: Locator,
        ): VerticalDestination? {
            val index = findNativeVerticalFlowItemIndexForTarget(items, chapters, locator) ?: return null
            // Resolve the text fragment at request time, never from a search animation frame.
            val block = findNativeVerticalFlowTextBlockForTarget(chapters, locator)
                ?.takeIf { it.blockIndex == locator.blockIndex }
            return VerticalDestination(locator, items[index].key, block, index)
        }
    }
}

internal class VerticalPlacement(
    private val flow: VerticalChapters,
    private val list: LazyListState,
    private val layouts: Map<String, Triple<TextLayoutResult, LayoutCoordinates, TextContentBlock>>,
    private val viewport: () -> Rect,
) {
    // Placement callbacks and scroll commands run on Main. Composition never reads these.
    private val coordinates = mutableMapOf<String, LayoutCoordinates>()

    @Composable
    fun track(key: String): Modifier {
        DisposableEffect(this, key) {
            onDispose { coordinates.remove(key) }
        }
        return Modifier.onGloballyPositioned { coordinates[key] = it }
    }

    suspend fun seek(locator: Locator, animate: Boolean, keepVisible: Boolean): Boolean {
        flow.ensurePlaceholders()
        if (flow.chapters?.getOrNull(locator.chapterIndex)?.isLoaded != true) {
            flow.loadChapter(locator.chapterIndex, reason = "locator")
            withFrameNanos { }
        }
        val chapters = flow.chapters ?: return false
        val items = flow.scrollIndex.itemsFor(chapters)
        val target = VerticalDestination.resolve(items, chapters, locator) ?: return false
        if (align(target, animate, keepVisible, initial = true)) return true

        val index = target.indexIn(items)
        if (animate) list.animateScrollToItem(index) else list.scrollToItem(index)
        repeat(4) {
            withFrameNanos { }
            if (align(target, animate, keepVisible, initial = false)) return true
        }
        // A successful item jump still counts if no text line was measured.
        return true
    }

    private suspend fun align(
        target: VerticalDestination,
        animate: Boolean,
        keepVisible: Boolean,
        initial: Boolean,
    ): Boolean {
        val bounds = viewport()
        val offset = lineOffset(target, bounds) ?: return false
        val delta = if (keepVisible) nativeVerticalCenteredScrollDelta(offset, bounds.height) else offset
        if (abs(delta) > 1f) {
            if (animate) list.animateScrollBy(delta) else list.scrollBy(delta)
        }
        // Even an already aligned line may need the explicit initial list anchor.
        return !initial || keepVisible || abs(offset) > 1f
    }

    suspend fun search(locator: Locator, animate: Boolean): Boolean {
        if (!flow.loadChapter(locator.chapterIndex, reason = "search")) return false
        val chapters = flow.chapters.orEmpty()
        if (chapters.getOrNull(locator.chapterIndex)?.blocks.isNullOrEmpty()) return false
        val items = snapshotFlow { flow.items }.first { current ->
            current.any { it.chapterIndex == locator.chapterIndex && it.block != null }
        }
        val target = VerticalDestination.resolve(items, chapters, locator) ?: return false
        return list.seekSearchLine(
            viewportHeight = viewport().height,
            animated = animate,
            targetIndex = { target.indexIn(flow.items) },
            hasBlock = { flow.items.getOrNull(it)?.block != null },
            lineOffset = { lineOffset(target, viewport()) }
        )
    }

    private fun lineOffset(target: VerticalDestination, bounds: Rect): Float? {
        // LazyColumn can recycle an attached node during backfill. A matching list index
        // or isAttached alone cannot identify the fragment, even on a refinement frame.
        if (bounds == Rect.Zero || !target.isVisibleIn(list.layoutInfo.visibleItemsInfo)) return null
        val fragment = target.textBlock
        val locator = target.locator
        val cfi = fragment?.cfi
        if (cfi != null) {
            val info = findSelectionLayout(layouts, cfi, locator.chapterIndex, getTextBlockCharOffset(fragment))
            if (info != null && info.third.blockIndex == locator.blockIndex) {
                val (layout, coords, block) = info
                if (coords.isAttached && layout.lineCount > 0) {
                    val offset = (locator.charOffset - getTextBlockCharOffset(block))
                        .coerceIn(0, block.content.text.length)
                    val line = runCatching { layout.getLineForOffset(offset) }
                        .getOrDefault(0)
                        .coerceIn(0, layout.lineCount - 1)
                    val y = runCatching { layout.getLineTop(line) }.getOrDefault(0f)
                    return coords.localToWindow(Offset(0f, y)).y - bounds.top
                }
            }
        }
        val coords = coordinates[target.key] ?: return null
        return if (coords.isAttached) coords.positionInWindow().y - bounds.top else null
    }
}
