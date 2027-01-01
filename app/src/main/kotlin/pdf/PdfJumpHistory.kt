package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.shared.pdf.SharedPdfJumpHistory

/**
 * Returns the pager page that represents the position when an explicit jump starts.
 * The visible/current page is authoritative during a pager transition; once settled, the
 * settled page avoids recording the page from the previous transition.
 */
internal fun authoritativePdfPaginationPageIndex(
    currentPageIndex: Int,
    settledPageIndex: Int,
    isScrollInProgress: Boolean,
): Int? {
    return if (isScrollInProgress) {
        currentPageIndex.takeIf { it >= 0 } ?: settledPageIndex.takeIf { it >= 0 }
    } else {
        settledPageIndex.takeIf { it >= 0 } ?: currentPageIndex.takeIf { it >= 0 }
    }
}

internal enum class PdfJumpStep { BACK, FORWARD }

/** Per pane and book. A history traversal updates the real departure page without recording a new jump. */
internal class PdfJumpHistory {
    private var history by mutableStateOf(SharedPdfJumpHistory())

    val backPage: Int? get() = history.backPage
    val forwardPage: Int? get() = history.forwardPage

    fun record(currentPage: Int, targetPage: Int, pageCount: Int) {
        history = history.record(currentPage, targetPage, pageCount)
    }

    fun clear() {
        history = history.clear()
    }

    fun prune(pageCount: Int) {
        history = history.pruned(pageCount)
    }

    fun step(direction: PdfJumpStep, currentPage: Int, pageCount: Int): Int? {
        val refreshed = history.updateCurrentLocation(currentPage, pageCount)
        val target = when (direction) {
            PdfJumpStep.BACK -> {
                history = refreshed.stepBack()
                refreshed.backPage
            }
            PdfJumpStep.FORWARD -> {
                history = refreshed.stepForward()
                refreshed.forwardPage
            }
        } ?: return null
        if (target in 0 until pageCount) return target
        prune(pageCount)
        return null
    }
}
