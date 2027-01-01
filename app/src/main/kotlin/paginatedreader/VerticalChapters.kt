package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.plainTextCharacterCount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

@Composable
internal fun rememberVerticalChapters(
    book: EpubBook,
    paginator: BookPaginator,
    listState: LazyListState
): VerticalChapters {
    val placeholders = remember(book) {
        book.chaptersForPagination.mapIndexed { chapterIndex, chapter ->
            NativeVerticalFlowChapter(
                chapterIndex = chapterIndex,
                title = chapter.title,
                blocks = emptyList(),
                isLoaded = false,
                estimatedLocationWeight = chapter.plainTextCharacterCount().coerceAtLeast(24)
            )
        }
    }
    val chapters = remember(paginator) { mutableStateOf<List<NativeVerticalFlowChapter>?>(null) }
    // A load can complete before LazyColumn sees the replacement. Compensate
    // against the index used by the last composition, never the next one.
    val index = rememberUpdatedState(remember(chapters.value) {
        NativeVerticalScrollIndex(buildNativeVerticalFlowItems(chapters.value.orEmpty()))
    })
    return remember(paginator, listState) {
        VerticalChapters(paginator, listState, placeholders, chapters, index)
    }
}

internal class VerticalChapters(
    private val paginator: BookPaginator,
    private val listState: LazyListState,
    private val placeholders: List<NativeVerticalFlowChapter>,
    state: MutableState<List<NativeVerticalFlowChapter>?>,
    index: State<NativeVerticalScrollIndex>
) {
    private val chapterLoads = VerticalChapterLoads()
    var chapters by state
        private set
    val scrollIndex by index
    val items get() = scrollIndex.items
    var isFlowLoading by mutableStateOf(true)
        private set
    var didInitialScroll by mutableStateOf(false)

    suspend fun open(initialNativeLocator: Locator?, initialNativePageIndex: Int) {
        if (placeholders.isEmpty()) {
            chapters = emptyList()
            isFlowLoading = false
            return
        }

        ensurePlaceholders()
        val initialChapter = (
            initialNativeLocator?.chapterIndex
                ?: paginator.findChapterIndexForPage(initialNativePageIndex)
                ?: 0
            ).coerceIn(0, placeholders.lastIndex)
        loadChapter(initialChapter, reason = "initial")
        isFlowLoading = false
    }

    suspend fun warmUp() {
        snapshotFlow {
            didInitialScroll to items.getOrNull(listState.firstVisibleItemIndex)?.chapterIndex
        }
            .collectLatest { (initialScrollComplete, visibleChapter) ->
                if (!initialScrollComplete) return@collectLatest
                val anchorChapter = visibleChapter ?: return@collectLatest
                val warmupOrder = nativeVerticalChapterWarmupOrder(
                    chapterCount = placeholders.size,
                    anchorChapter = anchorChapter
                )
                warmupOrder.forEachIndexed { priority, chapterIndex ->
                    if (!currentCoroutineContext().isActive) return@collectLatest
                    if (priority > 0) {
                        while (currentCoroutineContext().isActive && listState.isScrollInProgress) {
                            delay(80L)
                        }
                    }
                    loadChapter(chapterIndex, reason = if (priority == 0) "visible" else "visible_prefetch_$priority")
                    if (priority > 0) delay(48L)
                }
            }
    }

    fun ensurePlaceholders() {
        val current = chapters
        if (current == null || current.size != placeholders.size) {
            chapters = placeholders
        }
    }

    suspend fun loadChapter(chapterIndex: Int, reason: String): Boolean {
        if (chapterIndex !in placeholders.indices) return false
        return chapterLoads.load(chapterIndex, { chapters?.getOrNull(chapterIndex)?.isLoaded == true }) {
            val startMs = System.currentTimeMillis()
            Timber.tag(NATIVE_VERTICAL_UI_LOAD_LOG_TAG).d(
                "chapter_load_start reason=$reason chapter=$chapterIndex loaded=false"
            )
            val chapter = placeholders[chapterIndex]
            val blocks = try {
                paginator.getFlowBlocksForSpineItem(chapterIndex)
            } catch (e: CancellationException) {
                Timber.tag(NATIVE_VERTICAL_UI_LOAD_LOG_TAG).d(
                    "chapter_load_cancelled reason=$reason chapter=$chapterIndex durationMs=${System.currentTimeMillis() - startMs}"
                )
                throw e
            } catch (e: Exception) {
                Timber.tag(NATIVE_VERTICAL_UI_LOAD_LOG_TAG).e(e, "chapter_load_error reason=$reason chapter=$chapterIndex")
                null
            }
            val updated = nativeVerticalFlowChaptersAfterLoadResult(
                currentChapters = chapters,
                placeholderChapters = placeholders,
                chapterIndex = chapterIndex,
                title = chapter.title,
                blocks = blocks,
                estimatedLocationWeight = chapter.estimatedLocationWeight
            ) ?: run {
                Timber.tag(NATIVE_VERTICAL_UI_LOAD_LOG_TAG).w(
                    "chapter_load_retryable reason=$reason chapter=$chapterIndex durationMs=${System.currentTimeMillis() - startMs}"
                )
                return@load false
            }
            // LazyColumn only indexes keys near the current viewport. A large
            // insertion above it can push the visible key outside that window.
            val first = listState.firstVisibleItemIndex
            val head = items.getOrNull(first)
            val shifted = if (didInitialScroll && !listState.isScrollInProgress && head != null &&
                listState.layoutInfo.visibleItemsInfo.any { it.index == first && it.key == head.key }
            ) {
                indexAfterBackfill(first, head.chapterIndex, chapterIndex, updated[chapterIndex].blocks.size)
            } else null
            chapters = updated
            if (shifted != null) listState.requestScrollToItem(shifted, listState.firstVisibleItemScrollOffset)
            Timber.tag(NATIVE_VERTICAL_UI_LOAD_LOG_TAG).d(
                "chapter_load_done reason=$reason chapter=$chapterIndex blocks=${blocks?.size ?: 0} durationMs=${System.currentTimeMillis() - startMs}"
            )
            true
        }
    }
}

/** Only consider placeholders actually in the restored viewport, nearest first. */
internal fun precedingPlaceholder(visible: List<NativeVerticalFlowItem>, target: Int): Int? =
    visible.lastOrNull {
        it.chapterIndex < target && it.kind == NativeVerticalFlowItemKind.UNLOADED_CHAPTER
    }?.chapterIndex

/** Gap items do not change. Each unloaded item becomes one empty item or N blocks. */
internal fun indexAfterBackfill(index: Int, visibleChapter: Int, loadedChapter: Int, blocks: Int): Int? =
    if (loadedChapter < visibleChapter && blocks > 1) index + blocks - 1 else null

// Serialize chapter publication and viewport compensation. A second request for
// the active chapter can finish as soon as it loads, ahead of unrelated prefetch.
internal class VerticalChapterLoads {
    private val lock = Mutex()
    private val loading = MutableStateFlow<Int?>(null)

    suspend inline fun load(chapter: Int, isLoaded: () -> Boolean, fetch: () -> Boolean): Boolean {
        if (isLoaded()) return true
        if (loading.value == chapter) {
            loading.first { it != chapter }
            if (isLoaded()) return true
        }
        return lock.withLock {
            if (isLoaded()) return@withLock true
            loading.value = chapter
            try {
                fetch()
            } finally {
                loading.value = null
            }
        }
    }
}
