package com.aryan.reader.epubreader

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.aryan.reader.shared.ReaderLocator
import com.aryan.reader.shared.ReaderSearchState
import com.aryan.reader.shared.SearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** One book and one excursion. Shared chrome reads committed results only.
 * Typing never enters the shared PDF debounce path. */
internal class EpubSearchSession(
    private val scope: CoroutineScope,
    private val search: suspend (String) -> List<SearchResult>,
) {
    val state = ReaderSearchState(scope, search)
    var draft by mutableStateOf("")
    var failed by mutableStateOf(false)
        private set
    var list by mutableStateOf(LazyListState())
        private set
    var origin: ReaderLocator? = null
        private set
    var thumbnail: EpubOverviewReturn? = null
        private set
    var navigation: Job? = null
        set(value) {
            field?.cancel()
            field = value
        }
    var returnFocus by mutableStateOf(-1)
        private set
    var previewed = false
        private set
    private var request = 0L
    private var queryJob: Job? = null

    fun open(at: ReaderLocator?, page: EpubOverviewReturn?) {
        if (state.isSearchActive) return
        origin = at
        thumbnail = page
        state.isSearchActive = true
        state.showSearchResultsPanel = false
    }

    fun submit() {
        val query = draft.trim()
        if (query.isEmpty() || !state.isSearchActive) return
        val ticket = ++request
        queryJob?.cancel()
        navigation = null
        failed = false
        returnFocus = -1
        list = LazyListState()
        state.searchQuery = query
        state.currentSearchResultIndex = -1
        state.searchResults = emptyList()
        state.showSearchResultsPanel = true
        state.isSearchInProgress = true
        queryJob = scope.launch {
            try {
                val hits = search(query)
                if (request == ticket) state.searchResults = hits
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (request == ticket) failed = true
            } finally {
                if (request == ticket) state.isSearchInProgress = false
            }
        }
    }

    fun select(index: Int): SearchResult? {
        val hit = state.searchResults.getOrNull(index) ?: return null
        navigation = null
        previewed = true
        state.currentSearchResultIndex = index
        state.showSearchResultsPanel = false
        returnFocus = -1
        return hit
    }

    fun results() {
        navigation = null
        returnFocus = state.currentSearchResultIndex
        state.currentSearchResultIndex = -1
        state.showSearchResultsPanel = true
    }

    fun close() {
        ++request
        queryJob?.cancel()
        queryJob = null
        navigation = null
        state.isSearchActive = false
        state.isSearchInProgress = false
        state.showSearchResultsPanel = false
        state.currentSearchResultIndex = -1
        state.searchQuery = ""
        state.searchResults = emptyList()
        draft = ""
        origin = null
        thumbnail = null
        previewed = false
        returnFocus = -1
        failed = false
    }
}
