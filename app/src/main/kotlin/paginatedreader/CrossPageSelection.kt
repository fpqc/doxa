package io.github.fpqc.doxa.paginatedreader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first

/**
 * One drag can arm one adjacent forward turn. Only the last book page of the
 * outgoing spread can carry the selection. The host owns the selection and
 * layouts. Hold the source selection only until it is replaced or the turn completes.
 */
internal class CrossPageSelection {
    private var armed: PaginatedSelection? = null
    private var pending by mutableStateOf<PendingCrossPageSelection?>(null)

    fun observeEdge(page: Int, selection: PaginatedSelection?, last: TextContentBlock?, dragging: Boolean) {
        if (dragging && last != null && selection?.endPageIndex == page &&
            selection.endBlockIndex == last.blockIndex &&
            selection.endBlockCharOffset == last.startCharOffsetInSource &&
            selection.endOffset >= last.content.length - 3
        ) {
            armed = selection
        } else if (armed?.endPageIndex == page && selection !== armed) {
            armed = null
        }
    }

    fun onTurn(previousSpread: Int, newSpread: Int, lastOutgoingPage: Int) {
        if (previousSpread != newSpread) {
            val source = armed
            pending = if (newSpread == previousSpread + 1 && source?.endPageIndex == lastOutgoingPage) {
                PendingCrossPageSelection(source)
            } else null
        }
        armed = null
    }

    fun requestFor(page: Int): PendingCrossPageSelection? =
        pending?.takeIf { it.fromPageIndex + 1 == page }

    // Layout registration writes a snapshot map. Await that write without polling,
    // but release the request if the selection or target changes in the meantime.
    suspend fun <T : Any> awaitTarget(
        request: PendingCrossPageSelection,
        current: () -> PaginatedSelection?,
        attached: () -> T?,
    ): T? {
        snapshotFlow { pending !== request || current() !== request.source || attached() != null }.first { it }
        if (!consume(request, current())) return null
        return attached()
    }

    // The target may have spent several frames waiting for an attached layout.
    fun consume(request: PendingCrossPageSelection, current: PaginatedSelection?): Boolean {
        if (request !== pending) return false
        pending = null
        return request.source === current
    }
}

// Request identity also keys the layout effect. Reversing and revisiting
// the same page within one frame must not reuse the previous effect.
internal class PendingCrossPageSelection(val source: PaginatedSelection) {
    val fromPageIndex get() = source.endPageIndex
}

internal fun crossPagePrefixEnd(text: String): Int {
    for (i in 10 until text.length) {
        if (!text[i].isLetterOrDigit()) return i
    }
    return minOf(text.length, 10)
}

internal fun PendingCrossPageSelection.extend(
    first: TextContentBlock,
    end: Int,
    rect: Rect
): PaginatedSelection {
    val page = fromPageIndex + 1
    val offset = first.startCharOffsetInSource
    val cfi = requireNotNull(first.cfi)
    val parts = source.textPerBlock.toMutableMap()
    parts[buildSelectionBlockKey(page, first.blockIndex, offset)] = first.content.text.substring(0, end)
    return PaginatedSelection(
        startBlockIndex = source.startBlockIndex,
        endBlockIndex = first.blockIndex,
        startBaseCfi = source.startBaseCfi,
        endBaseCfi = cfi,
        startOffset = source.startOffset,
        endOffset = end,
        text = parts.entries.sortedWith { a, b -> compareSelectionBlockKeys(a.key, b.key) }
            .joinToString(" ") { it.value },
        rect = rect,
        startPageIndex = source.startPageIndex,
        endPageIndex = page,
        startBlockCharOffset = source.startBlockCharOffset,
        endBlockCharOffset = offset,
        textPerBlock = parts
    )
}
