package io.github.fpqc.doxa

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

// Keep these above the section transition so navigating to Home cannot reset Library.
internal class CollectionScroll(
    val rows: LazyListState,
    val grid: LazyGridState,
    val results: LazyListState,
) {
    fun firstIndex(layout: LibraryLayout, searching: Boolean = false): Int = when {
        searching -> results.firstVisibleItemIndex
        layout == LibraryLayout.GRID -> grid.firstVisibleItemIndex
        else -> rows.firstVisibleItemIndex
    }

    fun requestIndex(layout: LibraryLayout, index: Int, searching: Boolean = false) {
        when {
            searching -> results.requestScrollToItem(index)
            layout == LibraryLayout.GRID -> grid.requestScrollToItem(index)
            else -> rows.requestScrollToItem(index)
        }
    }

    fun switchLayout(from: LibraryLayout, to: LibraryLayout) {
        if (from == to) return
        requestIndex(to, firstIndex(from))
    }
}

@Composable
internal fun rememberCollectionScroll(): CollectionScroll {
    val rows = rememberLazyListState()
    val grid = rememberLazyGridState()
    val results = rememberLazyListState()
    return remember(rows, grid, results) { CollectionScroll(rows, grid, results) }
}
