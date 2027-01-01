package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.EpubSearchMark
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.NativeSearchJump
import io.github.fpqc.doxa.shared.recordedJumpQuote
import io.github.fpqc.doxa.shared.search.bestReaderResultForLibraryHit
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.ReaderSearchState
import io.github.fpqc.doxa.shared.SearchResult
import kotlinx.coroutines.CancellationException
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
    var autoFocus by mutableStateOf(true)
        private set
    private var returning = false
    var navigation: Job? = null
        set(value) {
            returning = false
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

    var sliderHeightPx by mutableStateOf(0)
    var readingSpread by mutableStateOf<Int?>(null)
        private set

    fun enterPreview(
        spread: Int,
        move: Boolean,
        scroll: suspend (Int) -> Unit,
        canRead: () -> Boolean,
        hideBars: () -> Unit,
    ) {
        if (!state.isSearchActive) return
        if (move) interrupt()
        navigation = scope.launch {
            if (move) scroll(spread)
            currentCoroutineContext().ensureActive()
            if (canRead() && readPreview(spread)) hideBars()
        }
    }

    fun readPreview(spread: Int): Boolean {
        if (!state.isSearchActive) return false
        autoFocus = false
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

    fun open(at: ReaderLocator?, page: EpubOverviewReturn?, focus: Boolean = true) {
        if (state.isSearchActive) return
        if (readingSpread != null) close()
        navigation = null
        autoFocus = focus
        origin = at
        thumbnail = page
        state.isSearchActive = true
        state.showSearchResultsPanel = false
    }

    // Resolve a library hit only in the response to its own submission. A later
    // manual query with identical text must never inherit an automatic jump.
    var pendingPreview by mutableStateOf<Int?>(null)
        private set

    private var lastLayout: io.github.fpqc.doxa.paginatedreader.data.LayoutSources? = null

    suspend fun refresh(layout: io.github.fpqc.doxa.paginatedreader.data.LayoutSources) {
        if (lastLayout === layout) return
        val previous = lastLayout
        lastLayout = layout
        if (previous == null || !state.isSearchActive || state.searchQuery.isBlank()) return
        val ticket = request
        queryJob?.join()
        if (ticket != request || failed) return
        val next = try {
            layout.searchVisible(state.searchQuery)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            if (ticket == request) failed = true
            return
        }
        if (ticket != request || previous === lastLayout || lastLayout !== layout) return
        // Back or another tap can change the selection while this same query reflows.
        val selected = state.searchResults.getOrNull(state.currentSearchResultIndex)
        val index = next.indexOfFirst { hit ->
            selected != null && hit.locationInSource == selected.locationInSource &&
                hit.sourceMatch?.offset == selected.sourceMatch?.offset
        }
        state.searchResults = next
        state.currentSearchResultIndex = index
        mark = if (atOrigin) null else next.getOrNull(index)?.let { hit ->
            val match = hit.sourceMatch ?: return@let null
            EpubSearchMark(Locator(hit.locationInSource, match.block, match.character), match.length)
        }
    }

    fun submit(libraryQuote: String? = null, libraryChapter: Int? = null,
               resume: Pair<Int, Int>? = null, authored: Int? = null) {
        val query = draft.trim()
        if (query.isEmpty() || !state.isSearchActive) return
        pendingPreview = null
        val ticket = ++request
        queryJob?.cancel()
        navigation = null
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
                if (request != ticket) return@launch
                state.searchResults = hits
                if (resume != null) {
                    pendingPreview = hits.indexOfFirst {
                        it.locationInSource == resume.first && (if (authored != null) it.sourceMatch?.offset == authored
                            else it.occurrenceIndexInLocation == resume.second)
                    }.takeIf { it >= 0 }
                } else if (libraryQuote != null) {
                    pendingPreview = bestReaderResultForLibraryHit(libraryQuote, hits.map { it.snippet.text })
                        ?: hits.indexOfFirst { it.locationInSource == libraryChapter }.takeIf { it >= 0 }
                }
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
        pendingPreview = null
        navigation = null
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
        if (!returning) navigation = null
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

    /** Back may expose the list and close it before the pager reaches the origin.
     * Keep that one return alive. Selecting a new hit, opening a new search or
     * disposing the book still cancels it like any other movement. */
    fun leave(collapse: Boolean, moved: Boolean, restore: (ReaderLocator) -> Job): Exit {
        val destination = origin?.takeIf { previewed && moved && !returning }
        val action = exit(collapse, moved)
        when (action) {
            Exit.REWIND -> rewind()
            Exit.LIST -> results()
            Exit.CLOSE -> clearSession(keepReturn = returning)
        }
        if (destination != null) {
            previewed = false
            navigation = restore(destination)
            returning = true
        }
        return action
    }

    fun rewind() {
        navigation = null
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
        saveSlider: (EpubOverviewReturn, Locator?) -> Unit,
        record: (ReaderLocator?, ReaderLocator?) -> Unit,
        finish: () -> Unit,
    ) = whenSettled(index) {
        val marker = thumbnail
        if (!atOrigin) {
            if (useSlider && marker != null) {
                if (marker.position != position()) {
                    saveSlider(marker, origin?.toAndroidLocatorOrNull())
                }
            } else {
                record(landing?.takeUnless { dragged } ?: current(), origin)
            }
        }
        finish()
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
        moves: EpubViewportMoves,
        move: suspend (Int, Locator) -> Unit,
    ) {
        navigation = moves.launch(scope) {
            val exact = resolve { book.findStableLocatorForSearchResult(hit) }
            if (exact == null && hit.sourceMatch != null) return@launch
            val page = resolve { book.resolveJumpPage(exact, hit.locationInSource) }?.page ?: return@launch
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
        mark = if (exact) EpubSearchMark(target, hit.sourceMatch?.length ?: hit.query.trim().length) else null
    }

    var pendingRestore: Map<String, Any?>? = null

    fun restoreSearch(bookId: String): Boolean {
        val saved = pendingRestore ?: return false
        pendingRestore = null
        if (saved["book"] != bookId || state.isSearchActive) return false
        val marker = (saved["marker"] as? Int)?.let {
            EpubOverviewReturn(OverviewPagePosition(it, saved["offset"] as Int))
        }
        open(saved.searchOrigin(), marker, focus = false)
        draft = saved["query"] as String
        if (draft.isNotEmpty()) {
            val chapter = saved["chapter"] as? Int
            submit(resume = chapter?.let { it to (saved["occurrence"] as Int) }, authored = saved["source"] as? Int)
            list = LazyListState(saved["row"] as Int, saved["pixels"] as Int)
        }
        draft = saved["draft"] as String
        return true
    }

    fun close() = clearSession(keepReturn = false)

    private fun clearSession(keepReturn: Boolean) {
        pendingRestore = null
        readingSpread = null
        ++request
        pendingPreview = null
        queryJob?.cancel()
        queryJob = null
        if (!keepReturn) navigation = null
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
