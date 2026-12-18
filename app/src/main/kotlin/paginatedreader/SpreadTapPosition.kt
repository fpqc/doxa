package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.geometry.Offset

/** A text block or a page recognizes the tap in local coordinates. In a spread
 * the navigation zones span both pages. The pager observes the same pointer
 * before the children without consuming it or subscribing composition to moves. */
internal class SpreadTapPosition {
    private var position: Offset? = null

    fun record(point: Offset) {
        position = point
    }

    fun resolve(local: Offset, twoPage: Boolean): Offset =
        if (twoPage) position ?: local else local
}
