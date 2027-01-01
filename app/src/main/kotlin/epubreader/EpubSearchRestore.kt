package io.github.fpqc.doxa.epubreader

import kotlinx.coroutines.flow.first
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.SearchResult
import kotlinx.coroutines.CoroutineScope

@Composable
internal fun rememberBookSearch(
    bookId: String,
    scope: CoroutineScope,
    search: suspend (String) -> List<SearchResult>,
): EpubSearchSession = rememberSaveable(bookId, search, saver = mapSaver(
    save = { session: EpubSearchSession -> session.saveSearch(bookId) },
    restore = { saved -> EpubSearchSession(scope, search).apply { pendingRestore = saved } },
)) { EpubSearchSession(scope, search) }

// Re-query after the paginator is ready. Never retain snippets, bitmap thumbnails,
// jobs, or a page number as the identity of a match across layout changes.
internal fun EpubSearchSession.saveSearch(bookId: String): Map<String, Any?> {
    pendingRestore?.let { return it }
    if (!state.isSearchActive) return emptyMap()
    val hit = state.searchResults.getOrNull(pendingPreview ?: state.currentSearchResultIndex)
    return mapOf(
        "book" to bookId, "draft" to draft, "query" to state.searchQuery,
        "row" to list.firstVisibleItemIndex, "pixels" to list.firstVisibleItemScrollOffset,
        "source" to hit?.sourceMatch?.offset,
        "chapter" to hit?.locationInSource, "occurrence" to hit?.occurrenceIndexInLocation,
        "marker" to thumbnail?.position?.chapter, "offset" to thumbnail?.position?.offset,
        "origin" to origin?.chapterIndex, "page" to origin?.pageIndex,
        "block" to origin?.blockIndex, "char" to origin?.charOffset, "cfi" to origin?.cfi,
    )
}

internal fun Map<String, Any?>.searchOrigin(): ReaderLocator? {
    val chapter = get("origin") as? Int ?: return null
    return ReaderLocator(chapterIndex = chapter, pageIndex = get("page") as? Int,
        blockIndex = get("block") as? Int, charOffset = get("char") as? Int, cfi = get("cfi") as? String)
}

@Composable
internal fun rememberReaderSearch(
    bookId: String,
    epubBook: io.github.fpqc.doxa.epub.EpubBook,
    layout: EpubLayoutSession,
    replacements: EpubReplacementRules,
    scope: CoroutineScope,
): EpubSearchSession {
    val paginator by layout.paginatorState
    val fallbackSearcher = remember(epubBook, replacements, layout) {
        createEpubSearcher(
            epubBook = epubBook,
            replacementPreferences = { replacements.text.value },
            replacementFileId = bookId,
            nativeText = { index ->
                paginator?.getChapterTextBlocks(index)?.map { it.content.text }
            },
        )
    }

    val epubSearcher = remember(fallbackSearcher) {
        suspend fun runSearch(query: String): List<io.github.fpqc.doxa.shared.SearchResult> {
            val book = snapshotFlow { paginator as? BookPaginator }.first { it != null }
            return book?.layoutSources?.searchVisible(query) ?: fallbackSearcher(query)
        }
        ::runSearch
    }
    return rememberBookSearch(bookId, scope, epubSearcher)
}
