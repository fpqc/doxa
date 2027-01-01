package io.github.fpqc.doxa.paginatedreader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect

/**
 * One drag can arm one adjacent forward turn. Only the last book page of the
 * outgoing spread can carry the selection. The host owns the selection and
 * layouts. This state lives beside the pager and retains only page indices.
 */
internal class CrossPageSelection {
    private var armedPage: Int? = null
    private var pending by mutableStateOf<PendingCrossPageSelection?>(null)

    fun observeEdge(page: Int, selection: PaginatedSelection?, last: TextContentBlock?, dragging: Boolean) {
        if (dragging && last != null && selection?.endPageIndex == page &&
            selection.endBlockIndex == last.blockIndex &&
            selection.endBlockCharOffset == last.startCharOffsetInSource &&
            selection.endOffset >= last.content.length - 3
        ) {
            armedPage = page
        } else if (!dragging && selection == null && armedPage == page) {
            armedPage = null
        }
    }

    fun onTurn(previousSpread: Int, newSpread: Int, lastOutgoingPage: Int) {
        if (previousSpread != newSpread) {
            pending = if (newSpread == previousSpread + 1 && armedPage == lastOutgoingPage) {
                PendingCrossPageSelection(lastOutgoingPage)
            } else null
        }
        armedPage = null
    }

    fun requestFor(page: Int): PendingCrossPageSelection? =
        pending?.takeIf { it.fromPageIndex + 1 == page }

    // The target may have spent several frames waiting for an attached layout.
    fun consume(request: PendingCrossPageSelection): Boolean {
        if (request !== pending) return false
        pending = null
        return true
    }
}

// Request identity also keys the layout effect. Reversing and revisiting
// the same page within one frame must not reuse the previous effect.
internal class PendingCrossPageSelection(val fromPageIndex: Int)

internal fun crossPagePrefixEnd(text: String): Int {
    for (i in 10 until text.length) {
        if (!text[i].isLetterOrDigit()) return i
    }
    return minOf(text.length, 10)
}

internal fun PendingCrossPageSelection.extend(
    previous: PaginatedSelection?,
    first: TextContentBlock,
    end: Int,
    rect: Rect
): PaginatedSelection {
    val page = fromPageIndex + 1
    val offset = first.startCharOffsetInSource
    val cfi = requireNotNull(first.cfi)
    val parts = previous?.textPerBlock.orEmpty().toMutableMap()
    parts[buildSelectionBlockKey(page, first.blockIndex, offset)] = first.content.text.substring(0, end)
    return PaginatedSelection(
        startBlockIndex = previous?.startBlockIndex ?: first.blockIndex,
        endBlockIndex = first.blockIndex,
        startBaseCfi = previous?.startBaseCfi ?: cfi,
        endBaseCfi = cfi,
        startOffset = previous?.startOffset ?: 0,
        endOffset = end,
        text = parts.entries.sortedWith { a, b -> compareSelectionBlockKeys(a.key, b.key) }
            .joinToString(" ") { it.value },
        rect = rect,
        startPageIndex = previous?.startPageIndex ?: fromPageIndex,
        endPageIndex = page,
        startBlockCharOffset = previous?.startBlockCharOffset ?: offset,
        endBlockCharOffset = offset,
        textPerBlock = parts
    )
}
