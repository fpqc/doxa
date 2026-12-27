package io.github.fpqc.doxa.pdf

import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import io.github.fpqc.doxa.shared.reader.ReaderSettings

// A slot is only meaningful in one spread layout. Keep the exact page
// while it remains visible, including the second page of a pair.
private class PdfPageFocus(var page: Int = 0)

@Composable
internal fun rememberPdfSpreadPager(
    document: String,
    settings: ReaderSettings,
    starts: List<Int>,
    count: Int,
    tracking: Boolean,
): PagerState {
    val focus = remember(document) { PdfPageFocus() }
    val pager = key(settings.pageSpreadMode, settings.pdfFirstPageStandaloneInSpread) {
        val initial = remember {
            val index = starts.binarySearch(focus.page)
            if (index >= 0) index else (-index - 2).coerceAtLeast(0)
        }
        rememberPagerState(initialPage = initial) { count }
    }
    if (tracking && starts.isNotEmpty()) {
        val slot = pager.currentPage.coerceIn(starts.indices)
        val first = starts[slot]
        val next = starts.getOrNull(slot + 1) ?: (first + 2)
        SideEffect {
            if (focus.page !in first until next) focus.page = first
        }
    }
    return pager
}
