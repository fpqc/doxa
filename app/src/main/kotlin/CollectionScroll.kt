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

    suspend fun reveal(index: Int, layout: LibraryLayout, searching: Boolean) {
        if (!searching && layout == LibraryLayout.GRID) {
            val info = grid.layoutInfo
            val cell = info.visibleItemsInfo.find { it.index == index }
            if (cell == null || cell.offset.y + cell.size.height > info.viewportEndOffset) grid.scrollToItem(index)
        } else {
            val list = if (searching) results else rows
            val info = list.layoutInfo
            val row = info.visibleItemsInfo.find { it.index == index }
            if (row == null || row.offset + row.size > info.viewportEndOffset) list.scrollToItem(index)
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
