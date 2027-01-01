package io.github.fpqc.doxa.shared.pdf

import io.github.fpqc.doxa.shared.AnnotationIdentity
import io.github.fpqc.doxa.shared.reader.ReaderSettings
import io.github.fpqc.doxa.shared.PdfDisplayMode
import io.github.fpqc.doxa.shared.SearchHighlightMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class SharedPdfSearchResult(
    val pageIndex: Int,
    val preview: String,
    val matchIndex: Int,
    val matchLength: Int = 0,
    val boundsList: List<PdfPageBounds> = emptyList(),
    /** Offset of the match within [preview], or -1 when unknown (snippet bolding). */
    val matchIndexInPreview: Int = -1,
)

@Serializable
data class SharedPdfBookmark(
    val pageIndex: Int,
    val label: String = "",
    val createdAt: Long = 0L,
    val identity: AnnotationIdentity? = null,
    val insertionId: String? = null,
)

/** Formats a spread-aware compact page label, mirroring Android's pdfPageRangeLabel. */
fun sharedPdfPageRangeLabel(pageLabel: String, pageCount: Int): String {
    val range = pageLabel.ifBlank { "1" }
    return "$range/${pageCount.coerceAtLeast(1)}"
}

@Serializable
data class SharedPdfBookmarkStore(
    val version: Int = 1,
    val bookmarks: List<SharedPdfBookmark> = emptyList()
)

@Serializable
data class SharedPdfBlankPageInsertion(
    val afterPdfIndex: Int,
    val widthPx: Float = 595f,
    val heightPx: Float = 842f,
    val id: String = "",
    val wasManuallyAdded: Boolean = true,
)

sealed interface SharedPdfVirtualPage {
    data class PdfPage(val pdfIndex: Int) : SharedPdfVirtualPage
    data class BlankPage(val insertion: SharedPdfBlankPageInsertion) : SharedPdfVirtualPage
}

/**
 * Builds the display layout for a PDF: pdf pages in order with blank pages inserted
 * after their target pdf page. Blank pages inserted at the same slot keep insertion order.
 * Insertions pointing past the last page (or before the first) are clamped.
 */
fun buildSharedPdfVirtualPageLayout(
    pageCount: Int,
    insertions: List<SharedPdfBlankPageInsertion>,
): List<SharedPdfVirtualPage> {
    val safeCount = pageCount.coerceAtLeast(0)
    val bySlot = HashMap<Int, MutableList<SharedPdfBlankPageInsertion>>()
    insertions.forEach { insertion ->
        val slot = insertion.afterPdfIndex.coerceIn(0, (safeCount - 1).coerceAtLeast(0))
        bySlot.getOrPut(slot) { mutableListOf() }.add(insertion)
    }
    val layout = mutableListOf<SharedPdfVirtualPage>()
    for (pdfIndex in 0 until safeCount) {
        layout.add(SharedPdfVirtualPage.PdfPage(pdfIndex))
        bySlot[pdfIndex]?.forEach { layout.add(SharedPdfVirtualPage.BlankPage(it)) }
    }
    return layout
}

/** The pdf page index displayed at [displayIndex], or null when that position is a blank page. */
fun sharedPdfPdfPageIndexAt(
    layout: List<SharedPdfVirtualPage>,
    displayIndex: Int,
): Int? = (layout.getOrNull(displayIndex) as? SharedPdfVirtualPage.PdfPage)?.pdfIndex

/** The display position at which the pdf page [pdfIndex] appears (first match; blanks shift it). */
fun sharedPdfDisplayIndexFor(
    layout: List<SharedPdfVirtualPage>,
    pdfIndex: Int,
): Int {
    val match = layout.indexOfFirst { it is SharedPdfVirtualPage.PdfPage && it.pdfIndex == pdfIndex }
    return if (match >= 0) match else layout.size
}

/**
 * The pdf page index to associate with [displayIndex]: the page itself for pdf pages,
 * or the preceding pdf page for blank pages (blanks always follow a pdf page).
 */
fun sharedPdfNearestPdfPageIndex(
    layout: List<SharedPdfVirtualPage>,
    displayIndex: Int,
): Int? {
    for (index in displayIndex.coerceAtLeast(0) downTo 0) {
        val pdfIndex = sharedPdfPdfPageIndexAt(layout, index) ?: continue
        return pdfIndex
    }
    return null
}

@Serializable
data class SharedPdfReaderStore(
    val version: Int = 3,
    val pageIndex: Int = 0,
    val pageCount: Int = 0,
    val displayMode: PdfDisplayMode = PdfDisplayMode.PAGINATION,
    val themeId: String = "no_theme",
    val reverseColorMode: PdfReverseColorMode = PdfReverseColorMode.RGB,
    val preserveImageColors: Boolean = false,
    val zoom: Float = PdfZoomSpec().default,
    val isScrollLocked: Boolean = false,
    val lockedZoomScale: Float = 1f,
    val lockedZoomOffsetX: Float = 0f,
    val lockedZoomOffsetY: Float = 0f,
    val selectedTool: PdfInkTool = PdfInkTool.NONE,
    val selectedColorArgb: Int = SharedPdfAnnotationDefaults.configFor(PdfInkTool.NONE).colorArgb,
    val strokeWidth: Float = SharedPdfAnnotationDefaults.configFor(PdfInkTool.NONE).strokeWidth,
    val isTextSelectionMode: Boolean = false,
    val bookmarks: List<SharedPdfBookmark> = emptyList(),
    val annotations: List<SharedPdfAnnotation> = emptyList(),
    val blankPageInsertions: List<SharedPdfBlankPageInsertion> = emptyList(),
    val penPalette: List<Int> = SharedPdfAnnotationDefaults.penPalette,
    /** Android's five-slot PDF highlighter palette, persisted with reader state. */
    val highlighterPalette: List<Int> = SharedPdfHighlighterPalette.defaultColors,
    /** Whether PDF highlighter strokes should snap to a straight line. */
    val isHighlighterSnapEnabled: Boolean = false,
    val lastActivePenTool: PdfInkTool = PdfInkTool.PEN,
    val lastActiveHighlighterTool: PdfInkTool = PdfInkTool.HIGHLIGHTER,
    val richTextDocumentJson: String = ""
)

object SharedPdfBookmarkSerializer {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    fun encode(bookmarks: List<SharedPdfBookmark>): String {
        return json.encodeToString(SharedPdfBookmarkStore(bookmarks = bookmarks))
    }

    fun decode(raw: String): List<SharedPdfBookmark> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<SharedPdfBookmarkStore>(raw).bookmarks
        }.getOrElse {
            runCatching { json.decodeFromString<List<SharedPdfBookmark>>(raw) }.getOrDefault(emptyList())
        }
    }
}

object SharedPdfReaderStateSerializer {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    fun encode(state: SharedPdfReaderState): String {
        return json.encodeToString(
            SharedPdfReaderStore(
                pageIndex = state.pageIndex,
                pageCount = state.pageCount,
                displayMode = state.displayMode,
                themeId = state.themeId,
                reverseColorMode = state.reverseColorMode,
                preserveImageColors = state.preserveImageColors,
                zoom = state.zoom,
                isScrollLocked = state.isScrollLocked,
                lockedZoomScale = state.lockedZoomScale,
                lockedZoomOffsetX = state.lockedZoomOffsetX,
                lockedZoomOffsetY = state.lockedZoomOffsetY,
                selectedTool = state.selectedTool,
                selectedColorArgb = state.selectedColorArgb,
                strokeWidth = state.strokeWidth,
                isTextSelectionMode = state.isTextSelectionMode,
                bookmarks = state.bookmarks,
                annotations = state.annotations,
                blankPageInsertions = state.blankPageInsertions,
                penPalette = state.penPalette,
                highlighterPalette = state.highlighterPalette,
                isHighlighterSnapEnabled = state.isHighlighterSnapEnabled,
                lastActivePenTool = state.lastActivePenTool,
                lastActiveHighlighterTool = state.lastActiveHighlighterTool,
                richTextDocumentJson = state.richTextDocumentJson
            )
        )
    }

    fun decode(raw: String?, fallbackPageCount: Int = 1, fallbackPageIndex: Int = 0): SharedPdfReaderState? {
        if (raw.isNullOrBlank()) return null
        val store = runCatching { json.decodeFromString<SharedPdfReaderStore>(raw) }.getOrNull()
            ?: return null
        val restoredPageIndex = if (store.pageCount > 0) {
            store.pageIndex
        } else {
            store.pageIndex.takeIf { it > 0 } ?: fallbackPageIndex
        }.coerceAtLeast(0)
        val restoredPageCount = store.pageCount.takeIf { it > 0 }
            ?: maxOf(
                fallbackPageCount,
                restoredPageIndex + 1,
                store.bookmarks.maxOfOrNull { it.pageIndex + 1 } ?: 1,
                1
            )
        return SharedPdfReaderState(
            pageIndex = restoredPageIndex,
            pageCount = restoredPageCount,
            displayMode = store.displayMode,
            themeId = store.themeId,
            reverseColorMode = store.reverseColorMode,
            preserveImageColors = store.preserveImageColors,
            zoom = store.zoom,
            isScrollLocked = store.isScrollLocked,
            lockedZoomScale = store.lockedZoomScale,
            lockedZoomOffsetX = store.lockedZoomOffsetX,
            lockedZoomOffsetY = store.lockedZoomOffsetY,
            selectedTool = store.selectedTool,
            selectedColorArgb = store.selectedColorArgb,
            strokeWidth = store.strokeWidth,
            isTextSelectionMode = store.isTextSelectionMode,
            bookmarks = store.bookmarks,
            annotations = store.annotations,
            blankPageInsertions = store.blankPageInsertions,
            penPalette = store.penPalette,
            highlighterPalette = store.highlighterPalette,
            isHighlighterSnapEnabled = store.isHighlighterSnapEnabled,
            lastActivePenTool = store.lastActivePenTool,
            lastActiveHighlighterTool = store.lastActiveHighlighterTool,
            richTextDocumentJson = store.richTextDocumentJson
        ).coerced()
    }
}

data class SharedPdfJumpHistory(
    val pages: List<Int> = emptyList(),
    val cursor: Int = -1,
    val maxEntries: Int = 21
) {
    val backPage: Int? get() = pages.getOrNull(cursor - 1)
    val forwardPage: Int? get() = pages.getOrNull(cursor + 1)
    val hasJumpTargets: Boolean get() = backPage != null || forwardPage != null

    fun record(
        currentPageIndex: Int,
        targetPageIndex: Int,
        pageCount: Int
    ): SharedPdfJumpHistory {
        if (
            pageCount <= 0 ||
            currentPageIndex !in 0 until pageCount ||
            targetPageIndex !in 0 until pageCount ||
            currentPageIndex == targetPageIndex
        ) {
            return this
        }

        val pruned = pruned(pageCount)
        val nextPages = pruned.pages.toMutableList()
        var nextCursor = pruned.cursor

        while (nextPages.lastIndex > nextCursor) {
            nextPages.removeAt(nextPages.lastIndex)
        }

        if (nextCursor > 0 && nextPages.getOrNull(nextCursor - 1) == currentPageIndex) {
            nextPages[nextCursor] = targetPageIndex
            return copy(
                pages = nextPages,
                cursor = nextCursor
            ).bounded()
        }

        if (nextCursor == -1 || nextPages.getOrNull(nextCursor) != currentPageIndex) {
            nextPages += currentPageIndex
            nextCursor = nextPages.lastIndex
        }

        if (nextPages.lastOrNull() != targetPageIndex) {
            nextPages += targetPageIndex
            nextCursor = nextPages.lastIndex
        }

        return copy(
            pages = nextPages,
            cursor = nextCursor
        ).bounded()
    }

    /**
     * Refreshes the entry at the cursor with the position the reader is actually showing.
     *
     * Explicit navigation records a destination before the scroll starts, so a manual scroll
     * after that navigation can leave the cursor entry stale. Updating that entry immediately
     * before stepping back or forward keeps the history target anchored to the real position
     * without creating a new history entry.
     */
    fun updateCurrentLocation(
        currentPageIndex: Int,
        pageCount: Int
    ): SharedPdfJumpHistory {
        if (pageCount <= 0 || currentPageIndex !in 0 until pageCount) return this

        val pruned = pruned(pageCount)
        val currentIndex = pruned.cursor.takeIf { it in pruned.pages.indices } ?: return pruned
        if (pruned.pages[currentIndex] == currentPageIndex) return pruned

        val nextPages = pruned.pages.toMutableList()
        nextPages[currentIndex] = currentPageIndex
        return pruned.copy(pages = nextPages).bounded()
    }

    fun pruned(pageCount: Int): SharedPdfJumpHistory {
        if (pageCount <= 0) return clear()
        val nextPages = pages.toMutableList()
        var nextCursor = cursor
        var index = nextPages.lastIndex
        while (index >= 0) {
            if (nextPages[index] !in 0 until pageCount) {
                nextPages.removeAt(index)
                if (nextCursor >= index) nextCursor--
            }
            index--
        }
        return copy(
            pages = nextPages,
            cursor = nextCursor.coerceIn(-1, nextPages.lastIndex)
        ).bounded()
    }

    fun stepBack(): SharedPdfJumpHistory {
        return if (backPage == null) this else copy(cursor = (cursor - 1).coerceAtLeast(0))
    }

    fun stepForward(): SharedPdfJumpHistory {
        return if (forwardPage == null) this else copy(cursor = (cursor + 1).coerceAtMost(pages.lastIndex))
    }

    fun clear(): SharedPdfJumpHistory = copy(pages = emptyList(), cursor = -1)

    private fun bounded(): SharedPdfJumpHistory {
        val safeMaxEntries = maxEntries.coerceAtLeast(2)
        if (pages.size <= safeMaxEntries) {
            return copy(cursor = cursor.coerceIn(-1, pages.lastIndex))
        }
        val overflow = pages.size - safeMaxEntries
        return copy(
            pages = pages.drop(overflow),
            cursor = (cursor - overflow).coerceIn(-1, pages.size - overflow - 1)
        )
    }
}

data class SharedPdfReaderViewport(
    val pageIndex: Int = 0,
    val displayMode: PdfDisplayMode = PdfDisplayMode.PAGINATION,
    val zoom: Float = PdfZoomSpec().default,
    val horizontalScrollOffset: Int = 0,
    val paginatedVerticalScrollOffset: Int = 0,
    val verticalFirstPageIndex: Int = pageIndex,
    val verticalFirstPageScrollOffset: Int = 0
) {
    fun sanitized(
        pageCount: Int,
        zoomSpec: PdfZoomSpec = PdfZoomSpec()
    ): SharedPdfReaderViewport {
        val lastPageIndex = (pageCount.coerceAtLeast(0) - 1).coerceAtLeast(0)
        val safeZoom = if (zoom.isFinite() && zoom > 0f) zoom else zoomSpec.default
        return copy(
            pageIndex = pageIndex.coerceIn(0, lastPageIndex),
            zoom = zoomSpec.clamp(safeZoom),
            horizontalScrollOffset = horizontalScrollOffset.coerceAtLeast(0),
            paginatedVerticalScrollOffset = paginatedVerticalScrollOffset.coerceAtLeast(0),
            verticalFirstPageIndex = verticalFirstPageIndex.coerceIn(0, lastPageIndex),
            verticalFirstPageScrollOffset = verticalFirstPageScrollOffset.coerceAtLeast(0)
        )
    }
}

data class SharedPdfReaderState(
    val pageIndex: Int = 0,
    val pageCount: Int = 0,
    val displayMode: PdfDisplayMode = PdfDisplayMode.PAGINATION,
    val themeId: String = "no_theme",
    /** Persisted independently so changing the reverse theme never changes the legacy RGB default. */
    val reverseColorMode: PdfReverseColorMode = PdfReverseColorMode.RGB,
    val preserveImageColors: Boolean = false,
    val zoom: Float = PdfZoomSpec().default,
    val isScrollLocked: Boolean = false,
    val lockedZoomScale: Float = 1f,
    val lockedZoomOffsetX: Float = 0f,
    val lockedZoomOffsetY: Float = 0f,
    val isSearchActive: Boolean = false,
    val showSearchResultsPanel: Boolean = true,
    val searchQuery: String = "",
    val activeSearchResultIndex: Int = -1,
    val searchHighlightMode: SearchHighlightMode = SearchHighlightMode.ALL,
    val selectedTool: PdfInkTool = PdfInkTool.NONE,
    val selectedColorArgb: Int = SharedPdfAnnotationDefaults.configFor(PdfInkTool.NONE).colorArgb,
    val strokeWidth: Float = SharedPdfAnnotationDefaults.configFor(PdfInkTool.NONE).strokeWidth,
    val isTextSelectionMode: Boolean = false,
    val bookmarks: List<SharedPdfBookmark> = emptyList(),
    val selectedAnnotationId: String? = null,
    val annotations: List<SharedPdfAnnotation> = emptyList(),
    val blankPageInsertions: List<SharedPdfBlankPageInsertion> = emptyList(),
    val toolConfigs: Map<PdfInkTool, PdfToolConfig> = emptyMap(),
    val penPalette: List<Int> = SharedPdfAnnotationDefaults.penPalette,
    val highlighterPalette: List<Int> = SharedPdfHighlighterPalette.defaultColors,
    val isHighlighterSnapEnabled: Boolean = false,
    val lastActivePenTool: PdfInkTool = PdfInkTool.PEN,
    val lastActiveHighlighterTool: PdfInkTool = PdfInkTool.HIGHLIGHTER,
    val richTextDocumentJson: String = ""
) {
    val safePageCount: Int get() = pageCount.coerceAtLeast(0)
    val displayPageCount: Int get() = safePageCount + blankPageInsertions.size.coerceAtLeast(0)
    val lastPageIndex: Int get() = (displayPageCount - 1).coerceAtLeast(0)
    val lastPdfPageIndex: Int get() = (safePageCount - 1).coerceAtLeast(0)
    val canGoPrevious: Boolean get() = pageIndex > 0
    val canGoNext: Boolean get() = pageIndex < lastPageIndex
    val progressPercent: Float get() = ((pageIndex + 1).toFloat() / displayPageCount.coerceAtLeast(1)) * 100f
    val virtualPageLayout: List<SharedPdfVirtualPage>
        get() = buildSharedPdfVirtualPageLayout(pageCount, blankPageInsertions)
    val currentPdfPageIndex: Int? get() = sharedPdfPdfPageIndexAt(virtualPageLayout, pageIndex)
    val currentNearestPdfPageIndex: Int? get() = sharedPdfNearestPdfPageIndex(virtualPageLayout, pageIndex)

    fun coerced(zoomSpec: PdfZoomSpec = PdfZoomSpec()): SharedPdfReaderState {
        val safePage = pageIndex.coerceIn(0, lastPageIndex)
        return copy(
            pageIndex = safePage,
            pageCount = safePageCount,
            activeSearchResultIndex = activeSearchResultIndex.coerceAtLeast(-1),
            zoom = zoomSpec.clamp(zoom),
            lockedZoomScale = lockedZoomScale.takeIf { it.isFinite() }
                ?.coerceIn(PDF_MIN_ZOOM_SCALE, PDF_MAX_ZOOM_SCALE) ?: PDF_MIN_ZOOM_SCALE,
            lockedZoomOffsetX = lockedZoomOffsetX.takeIf { it.isFinite() } ?: 0f,
            lockedZoomOffsetY = lockedZoomOffsetY.takeIf { it.isFinite() } ?: 0f,
            bookmarks = bookmarks.normalizedBookmarks(lastPdfPageIndex),
            annotations = annotations.map { it.sanitizedSharedPdfTextAnnotation() },
            penPalette = penPalette.sanitizedSharedPdfPenPalette(),
            highlighterPalette = SharedPdfHighlighterPalette(highlighterPalette).sanitized().colors,
            isHighlighterSnapEnabled = isHighlighterSnapEnabled,
            lastActivePenTool = lastActivePenTool.takeIf { it.isSharedPdfPenTool } ?: PdfInkTool.PEN,
            lastActiveHighlighterTool = lastActiveHighlighterTool.takeIf { it.isSharedPdfHighlighterTool }
                ?: PdfInkTool.HIGHLIGHTER,
            selectedAnnotationId = selectedAnnotationId?.takeIf { selectedId ->
                annotations.any { it.id == selectedId }
            }
        )
    }

    companion object {
        fun initial(
            pageCount: Int,
            initialPageIndex: Int = 0,
            zoomSpec: PdfZoomSpec = PdfZoomSpec()
        ): SharedPdfReaderState {
            val safePageCount = pageCount.coerceAtLeast(0)
            val lastPageIndex = (safePageCount - 1).coerceAtLeast(0)
            return SharedPdfReaderState(
                pageIndex = initialPageIndex.coerceIn(0, lastPageIndex),
                pageCount = safePageCount,
                zoom = zoomSpec.clamp(zoomSpec.default)
            )
        }
    }
}

fun pdfPaginationEdgeTarget(
    currentPage: Int,
    lastPage: Int,
    tappedLeftEdge: Boolean,
    rightToLeft: Boolean,
): Int? {
    val delta = when {
        tappedLeftEdge && rightToLeft -> 1
        tappedLeftEdge -> -1
        rightToLeft -> -1
        else -> 1
    }
    return (currentPage + delta).takeIf { it in 0..lastPage }
}

fun initialSharedPdfReaderState(
    persistedState: SharedPdfReaderState?,
    defaults: ReaderSettings,
    initialPageIndex: Int,
    highlighterPalette: SharedPdfHighlighterPalette = SharedPdfHighlighterPalette(),
    isHighlighterSnapEnabled: Boolean = false,
    isLocalTheme: Boolean = false,
    localThemeSettings: ReaderSettings? = null,
): SharedPdfReaderState {
    if (isLocalTheme) {
        val local = localThemeSettings
        return persistedState
            ?.copy(
                themeId = local?.themeId ?: persistedState.themeId,
                reverseColorMode = local?.pdfReverseColorMode ?: persistedState.reverseColorMode,
                preserveImageColors = local?.pdfPreserveImageColors ?: persistedState.preserveImageColors,
                highlighterPalette = highlighterPalette.sanitized().colors,
                isHighlighterSnapEnabled = isHighlighterSnapEnabled,
            )
            ?.coerced()
            ?: SharedPdfReaderState.initial(
                pageCount = (initialPageIndex.coerceAtLeast(0) + 1).coerceAtLeast(1),
                initialPageIndex = initialPageIndex,
            )
                .copy(
                    displayMode = PdfDisplayMode.VERTICAL_SCROLL,
                    themeId = local?.themeId ?: defaults.themeId ?: "no_theme",
                    reverseColorMode = local?.pdfReverseColorMode ?: defaults.pdfReverseColorMode,
                    preserveImageColors = local?.pdfPreserveImageColors ?: defaults.pdfPreserveImageColors,
                    highlighterPalette = highlighterPalette.sanitized().colors,
                    isHighlighterSnapEnabled = isHighlighterSnapEnabled,
                )
    }
    return persistedState
        ?.copy(
            themeId = defaults.themeId ?: persistedState.themeId,
            reverseColorMode = defaults.pdfReverseColorMode,
            preserveImageColors = defaults.pdfPreserveImageColors,
            highlighterPalette = highlighterPalette.sanitized().colors,
            isHighlighterSnapEnabled = isHighlighterSnapEnabled,
        )
        ?.coerced()
        // Opening is asynchronous. Preserve the requested restore page until the renderer reports
        // the real page count instead of clamping every non-zero restore to page zero.
        ?: SharedPdfReaderState.initial(
            pageCount = (initialPageIndex.coerceAtLeast(0) + 1).coerceAtLeast(1),
            initialPageIndex = initialPageIndex,
        )
            .copy(
                displayMode = PdfDisplayMode.VERTICAL_SCROLL,
                themeId = defaults.themeId ?: "no_theme",
                reverseColorMode = defaults.pdfReverseColorMode,
                preserveImageColors = defaults.pdfPreserveImageColors,
                highlighterPalette = highlighterPalette.sanitized().colors,
                isHighlighterSnapEnabled = isHighlighterSnapEnabled,
            )
}

private fun List<Int>.sanitizedSharedPdfPenPalette(): List<Int> {
    val defaults = SharedPdfAnnotationDefaults.penPalette
    val normalized = filter { it != 0 }.take(defaults.size)
    val filled = if (normalized.isEmpty()) {
        defaults
    } else {
        normalized + defaults.drop(normalized.size)
    }
    return filled.take(defaults.size)
}

private val PdfInkTool.isSharedPdfPenTool: Boolean
    get() = this == PdfInkTool.FOUNTAIN_PEN || this == PdfInkTool.PEN || this == PdfInkTool.PENCIL
private val PdfInkTool.isSharedPdfHighlighterTool: Boolean
    get() = this == PdfInkTool.HIGHLIGHTER || this == PdfInkTool.HIGHLIGHTER_ROUND

object SharedPdfSearchEngine {
    fun search(
        pageTexts: List<String>,
        query: String,
        previewRadiusBefore: Int = 70,
        previewRadiusAfter: Int = 100
    ): List<SharedPdfSearchResult> {
        val normalized = query.trim()
        if (normalized.isBlank()) return emptyList()
        return pageTexts.flatMapIndexed { pageIndex, text ->
            val matches = mutableListOf<SharedPdfSearchResult>()
            var startIndex = 0
            while (startIndex < text.length) {
                val matchIndex = text.indexOf(normalized, startIndex, ignoreCase = true)
                if (matchIndex < 0) break
                val (preview, matchInPreview) = text.previewAroundWithMatch(
                    index = matchIndex,
                    queryLength = normalized.length,
                    before = previewRadiusBefore,
                    after = previewRadiusAfter
                )
                matches += SharedPdfSearchResult(
                    pageIndex = pageIndex,
                    preview = preview,
                    matchIndex = matchIndex,
                    matchLength = normalized.length,
                    matchIndexInPreview = matchInPreview,
                )
                startIndex = matchIndex + normalized.length.coerceAtLeast(1)
            }
            matches
        }
    }

    fun highlightsForPage(
        results: List<SharedPdfSearchResult>,
        pageIndex: Int,
        activeResultIndex: Int,
        mode: SearchHighlightMode
    ): List<SharedPdfSearchResult> {
        return when (mode) {
            SearchHighlightMode.ALL -> results.filter { it.pageIndex == pageIndex }
            SearchHighlightMode.FOCUSED -> {
                val active = results.getOrNull(activeResultIndex)
                if (active?.pageIndex == pageIndex) listOf(active) else emptyList()
            }
        }
    }
}

class SharedPdfSearchIndex(
    val pageCount: Int = 0
) {
    private val pageTexts = LinkedHashMap<Int, String>()
    private val tokenPages = LinkedHashMap<String, MutableSet<Int>>()

    val indexedPageCount: Int
        get() = pageTexts.size

    fun hasPage(pageIndex: Int): Boolean = pageTexts.containsKey(pageIndex)

    fun pageText(pageIndex: Int): String? = pageTexts[pageIndex]

    fun indexedPages(): List<SharedPdfIndexedPage> {
        return pageTexts.entries
            .sortedBy { it.key }
            .map { SharedPdfIndexedPage(pageIndex = it.key, text = it.value) }
    }

    fun putPage(pageIndex: Int, text: String) {
        if (pageCount > 0 && pageIndex !in 0 until pageCount) return
        removePageTokens(pageIndex)
        pageTexts[pageIndex] = text
        text.searchTokens().forEach { token ->
            tokenPages.getOrPut(token) { linkedSetOf() } += pageIndex
        }
    }

    fun clear() {
        pageTexts.clear()
        tokenPages.clear()
    }

    fun search(
        query: String,
        previewRadiusBefore: Int = 70,
        previewRadiusAfter: Int = 100
    ): List<SharedPdfSearchResult> {
        val normalized = query.trim()
        if (normalized.isBlank()) return emptyList()
        val matcher = SharedPdfPhraseMatcher(normalized)
        val candidates = candidatePages(matcher.tokens)
        return candidates.flatMap { pageIndex ->
            val text = pageTexts[pageIndex].orEmpty()
            matcher.findAll(text).map { match ->
                val (preview, matchInPreview) = text.previewAroundWithMatch(
                    index = match.startIndex,
                    queryLength = match.length,
                    before = previewRadiusBefore,
                    after = previewRadiusAfter
                )
                SharedPdfSearchResult(
                    pageIndex = pageIndex,
                    preview = preview,
                    matchIndex = match.startIndex,
                    matchLength = match.length,
                    matchIndexInPreview = matchInPreview,
                )
            }
        }
    }

    private fun candidatePages(tokens: List<String>): List<Int> {
        if (tokens.isEmpty()) return pageTexts.keys.sorted()
        val candidateSets = tokens.map { token ->
            tokenPages.asSequence()
                .filter { (indexedToken, _) -> indexedToken.startsWith(token) }
                .flatMap { (_, pages) -> pages.asSequence() }
                .toSet()
        }
        if (candidateSets.any { it.isEmpty() }) return emptyList()
        return candidateSets
            .drop(1)
            .fold(candidateSets.first()) { acc, pages -> acc.intersect(pages) }
            .sorted()
    }

    private fun removePageTokens(pageIndex: Int) {
        if (!pageTexts.containsKey(pageIndex)) return
        val emptyTokens = mutableListOf<String>()
        tokenPages.forEach { (token, pages) ->
            pages.remove(pageIndex)
            if (pages.isEmpty()) emptyTokens += token
        }
        emptyTokens.forEach(tokenPages::remove)
    }
}

data class SharedPdfIndexedPage(
    val pageIndex: Int,
    val text: String
)

private data class SharedPdfPhraseMatch(
    val startIndex: Int,
    val length: Int
)

private class SharedPdfPhraseMatcher(query: String) {
    val tokens: List<String> = query.searchTokens()
    private val regex = query.toSearchPhraseRegex()
    private val literal = query.takeIf { regex == null }

    fun findAll(text: String): List<SharedPdfPhraseMatch> {
        return if (regex != null) {
            regex.findAll(text).map { match ->
                SharedPdfPhraseMatch(
                    startIndex = match.range.first,
                    length = match.range.last - match.range.first + 1
                )
            }.toList()
        } else {
            val needle = literal.orEmpty()
            val matches = mutableListOf<SharedPdfPhraseMatch>()
            var startIndex = 0
            while (startIndex < text.length) {
                val matchIndex = text.indexOf(needle, startIndex, ignoreCase = true)
                if (matchIndex < 0) break
                matches += SharedPdfPhraseMatch(matchIndex, needle.length)
                startIndex = matchIndex + needle.length.coerceAtLeast(1)
            }
            matches
        }
    }
}

private fun String.toSearchPhraseRegex(): Regex? {
    val tokens = trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    if (tokens.isEmpty()) return null
    // Android parity (PdfTextRepository.createPhraseRegex): matches are
    // anchored to a word start on the first token and joined by any
    // whitespace run. This applies to single-token queries too, so "ion"
    // matches "ionic" but not the tail of "citation".
    val prefix = if (all { it.code < 128 }) "\\b" else ""
    return runCatching {
        Regex(prefix + tokens.joinToString("\\s+") { Regex.escape(it) }, RegexOption.IGNORE_CASE)
    }.getOrNull()
}

private fun List<SharedPdfBookmark>.normalizedBookmarks(lastPageIndex: Int): List<SharedPdfBookmark> {
    return asSequence()
        .filter { it.pageIndex in 0..lastPageIndex }
        .distinctBy { it.identity?.itemId ?: it.insertionId ?: it.pageIndex.toString() }
        .sortedBy { it.pageIndex }
        .toList()
}

private fun String.previewAround(
    index: Int,
    queryLength: Int,
    before: Int,
    after: Int
): String = previewAroundWithMatch(index, queryLength, before, after).first

/**
 * Builds the [SharedPdfSearchResult.preview] snippet and returns the exact
 * offset of the matched span inside it, so result rows can bold the query
 * like Android's FTS/regex snippets do. Whitespace collapsing and trimming
 * are applied to the prefix before the match to compute the shift.
 */
private fun String.previewAroundWithMatch(
    index: Int,
    queryLength: Int,
    before: Int,
    after: Int
): Pair<String, Int> {
    val start = (index - before).coerceAtLeast(0)
    val end = (index + queryLength + after).coerceAtMost(length)
    val prefix = if (start > 0) "..." else ""
    val suffix = if (end < length) "..." else ""
    val segment = substring(start, end)
    val collapsed = segment.replace(Regex("\\s+"), " ")
    val collapsedPrefixLength = if (index > start) {
        segment.substring(0, index - start).replace(Regex("\\s+"), " ").length
    } else {
        0
    }
    val leadingTrimmed = collapsed.length - collapsed.trimStart().length
    val matchOffset = (prefix.length + collapsedPrefixLength - leadingTrimmed)
        .coerceIn(prefix.length, prefix.length + collapsed.trim().length)
    return prefix + collapsed.trim() + suffix to matchOffset
}

private fun String.searchTokens(): List<String> {
    val tokens = mutableListOf<String>()
    val current = StringBuilder()
    forEach { char ->
        if (char.isLetterOrDigit() || char == '_') {
            current.append(char.lowercaseChar())
        } else if (current.isNotEmpty()) {
            tokens += current.toString()
            current.setLength(0)
        }
    }
    if (current.isNotEmpty()) tokens += current.toString()
    return tokens.distinct()
}
