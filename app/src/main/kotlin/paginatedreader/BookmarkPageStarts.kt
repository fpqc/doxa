package io.github.fpqc.doxa.paginatedreader

import androidx.compose.runtime.mutableStateOf

/** Observe completed prefix tables without making background page lookups observe Compose state. */
internal class BookmarkPageStarts {
    private val starts = mutableStateOf(IntArray(0))

    // BookPaginator publishes a new immutable array for each correction.
    fun publish(snapshot: IntArray) { starts.value = snapshot }

    fun page(chapter: Int, offset: Int): Int? = starts.value.getOrNull(chapter)?.plus(offset)
}
