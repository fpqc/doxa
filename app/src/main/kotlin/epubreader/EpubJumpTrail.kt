package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.reader.ReaderJumpHistory

/** Book-scoped cursor. A layout's thumbnails belong to its visit and must not survive a reflow. */
internal class EpubJumpTrail {
    var history by mutableStateOf(ReaderJumpHistory())
        private set

    fun prune(chapterCount: Int) {
        history = history.pruned(chapterCount)
    }

    fun record(
        origin: ReaderLocator?,
        target: ReaderLocator?,
        chapterCount: Int,
        visit: EpubReturnVisit,
        preview: (Int) -> EpubOverviewReturn?,
    ) {
        val next = history.record(origin, target, chapterCount)
        if (next != history) land(next, origin, visit, preview)
    }

    /** Refresh the page being left without adding another entry to the trail. */
    fun follow(
        marker: ReaderLocator,
        current: ReaderLocator?,
        chapterCount: Int,
        visit: EpubReturnVisit,
        preview: (Int) -> EpubOverviewReturn?,
    ): ReaderLocator? {
        val before = history
        val refreshed = before.updateCurrentLocation(current, chapterCount)
        val next = when (marker) {
            before.backLocator -> refreshed.stepBack()
            before.forwardLocator -> refreshed.stepForward()
            else -> return null
        }
        if (next.cursor == refreshed.cursor) return null
        val destination = next.locators[next.cursor]
        // Pruning can move a different entry into the selected marker’s slot.
        if (destination != marker) return null
        val origin = refreshed.locators.getOrNull(refreshed.cursor)
        land(next, origin, visit, preview)
        return destination
    }

    private fun land(
        next: ReaderJumpHistory,
        origin: ReaderLocator?,
        visit: EpubReturnVisit,
        preview: (Int) -> EpubOverviewReturn?,
    ) {
        visit.landed(next, origin, origin?.pageIndex?.let(preview))
        history = next
    }
}
