package com.aryan.reader.epubreader

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.aryan.reader.paginatedreader.BookPaginator
import com.aryan.reader.paginatedreader.EpubSearchMark
import com.aryan.reader.paginatedreader.Locator
import com.aryan.reader.paginatedreader.NativeSearchJump
import com.aryan.reader.shared.recordedJumpQuote
import com.aryan.reader.shared.ReaderLocator
import com.aryan.reader.shared.ReaderSearchState
import com.aryan.reader.shared.SearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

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
    var mark by mutableStateOf<EpubSearchMark?>(null)
        private set
    var atOrigin by mutableStateOf(false)
        private set
    var landing by mutableStateOf<ReaderLocator?>(null)
        private set
    var previewed = false
        private set
    var dragged by mutableStateOf(false)
        private set
    private var request = 0L
    private var queryJob: Job? = null

    var readingSpread by mutableStateOf<Int?>(null)
        private set

    fun readPreview(spread: Int): Boolean {
        if (!state.isSearchActive || state.currentSearchResultIndex !in state.searchResults.indices) return false
        readingSpread = spread
        state.isSearchActive = false
        return true
    }

    fun settleReading(spread: Int) {
        if (readingSpread != null && readingSpread != spread) close()
    }

    fun resumeMatch(spread: Int) {
        settleReading(spread)
        if (readingSpread == null) return
        readingSpread = null
        state.isSearchActive = true
    }

    fun open(at: ReaderLocator?, page: EpubOverviewReturn?) {
        if (state.isSearchActive) return
        if (readingSpread != null) close()
        origin = at
        thumbnail = page
        state.isSearchActive = true
        state.showSearchResultsPanel = false
    }

    private var originJob: Job? = null

    // Ask the current document before the IME resizes it. Retain the pixel
    // fallback if the view is replaced or the user has already left the page.
    fun captureOrigin(query: suspend () -> EpubWebPosition) {
        if (!state.isSearchActive || previewed) return
        originJob?.cancel()
        originJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val exact = query() as? EpubWebPosition.Exact ?: return@launch
            currentCoroutineContext().ensureActive()
            if (!previewed && state.isSearchActive && origin?.chapterIndex == exact.locator.chapterIndex) {
                origin = exact.locator.toEpubJumpLocator(cfiOverride = exact.cfi)
            }
        }
    }

    fun submit() {
        val query = draft.trim()
        if (query.isEmpty() || !state.isSearchActive) return
        val ticket = ++request
        queryJob?.cancel()
        navigation = null
        webJump = null
        mark = null
        landing = null
        dragged = false
        atOrigin = false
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
        webJump = null
        mark = null
        landing = null
        dragged = false
        atOrigin = false
        previewed = true
        state.currentSearchResultIndex = index
        state.showSearchResultsPanel = false
        returnFocus = -1
        return hit
    }

    fun results() {
        navigation = null
        webJump = null
        mark = null
        landing = null
        dragged = false
        atOrigin = false
        returnFocus = state.currentSearchResultIndex
        state.currentSearchResultIndex = -1
        state.showSearchResultsPanel = true
    }

    enum class Exit { REWIND, LIST, CLOSE }

    fun exit(collapse: Boolean, moved: Boolean): Exit = when {
        state.currentSearchResultIndex < 0 -> Exit.CLOSE
        !collapse && !atOrigin && moved && origin != null -> Exit.REWIND
        else -> Exit.LIST
    }

    fun rewind() {
        navigation = null
        webJump = null
        mark = null
        landing = null
        atOrigin = true
        previewed = false
    }

    fun interrupt() {
        if (!state.isSearchActive || state.currentSearchResultIndex < 0) return
        navigation = null
        // Panning moves the viewport, not the selected occurrence.
        atOrigin = false
        previewed = true
        dragged = true
    }

    // Done can arrive before the first page is resolved. Commit only that
    // exact request, even if a later retarget selects the same ordinal.
    fun whenSettled(index: Int, commit: () -> Unit) {
        webJump?.let { pending ->
            pending.afterDispatch = { whenSettled(index, commit) }
            return
        }
        val job = navigation
        val ticket = request
        scope.launch {
            job?.join()
            if (job?.isCancelled != true && request == ticket && state.isSearchActive && navigation === job &&
                state.currentSearchResultIndex == index) commit()
        }
    }

    /** Done records one return path. A manual pan supersedes the selected locator. */
    fun keep(
        index: Int,
        useSlider: Boolean,
        position: () -> OverviewPagePosition?,
        current: () -> ReaderLocator?,
        saveSlider: (EpubOverviewReturn) -> Unit,
        record: (ReaderLocator?, ReaderLocator?) -> Unit,
        finish: () -> Unit,
    ) = whenSettled(index) {
        val marker = thumbnail
        if (!atOrigin) {
            if (useSlider && marker != null) {
                if (marker.position != position()) {
                    marker.anchor = origin?.toAndroidLocatorOrNull()
                    saveSlider(marker)
                }
            } else {
                record(landing?.takeUnless { dragged } ?: current(), origin)
            }
        }
        finish()
    }

    var webJump by mutableStateOf<WebSearchJump?>(null)
        private set

    fun queueWebJump(hit: SearchResult?) {
        webJump = hit?.let { WebSearchJump(it) }
    }

    fun takeWebJump(expected: WebSearchJump, chapter: Int, ownsReadyView: Boolean): WebSearchJump? {
        if (!ownsReadyView || webJump !== expected || expected.hit.locationInSource != chapter) return null
        webJump = null
        return expected
    }

    fun previewWeb(hit: SearchResult, chapter: Int, animate: Boolean = false, load: (Int, Int) -> Unit) {
        webJump = WebSearchJump(hit, animate && hit.locationInSource == chapter)
        if (hit.locationInSource != chapter) load(hit.locationInSource, hit.chunkIndex)
        landing = ReaderLocator(
            chapterIndex = hit.locationInSource,
            cfi = "android-search:${hit.chunkIndex}:${hit.occurrenceIndexInLocation}",
            textQuote = hit.recordedJumpQuote()
        )
    }

    var verticalJump by mutableStateOf<NativeSearchJump?>(null)
        private set

    internal suspend fun moveVertical(target: Locator) {
        val jump = NativeSearchJump(target)
        verticalJump = jump
        try {
            jump.awaitLanding()
        } finally {
            if (verticalJump === jump) verticalJump = null
        }
    }

    fun previewNative(
        hit: SearchResult,
        book: BookPaginator,
        vertical: Boolean,
        move: suspend (Int, Locator) -> Unit,
    ) {
        navigation = scope.launch {
            val exact = book.findStableLocatorForSearchResult(hit)
            val page = exact?.let { book.findStablePageForLocator(it) }
                ?: book.findStableChapterStartPage(hit.locationInSource) ?: return@launch
            val target = exact ?: book.getLocatorForPage(page) ?: Locator(hit.locationInSource, 0, 0)
            currentCoroutineContext().ensureActive()
            if (vertical) {
                // Publish the mark before layout so a drag can keep the selected occurrence.
                nativeLanding(hit, target, page, exact != null)
                moveVertical(target)
                return@launch
            }
            move(page, target)
            currentCoroutineContext().ensureActive()
            nativeLanding(hit, target, page, exact != null)
        }
    }

    internal fun nativeLanding(hit: SearchResult, target: Locator, page: Int, exact: Boolean) {
        landing = target.toEpubJumpLocator(page).copy(textQuote = hit.recordedJumpQuote())
        mark = if (exact) EpubSearchMark(target, hit.query.trim().length) else null
    }

    fun close() {
        originJob?.cancel()
        originJob = null
        readingSpread = null
        ++request
        queryJob?.cancel()
        queryJob = null
        navigation = null
        webJump = null
        mark = null
        landing = null
        dragged = false
        atOrigin = false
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
