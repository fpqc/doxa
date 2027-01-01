package io.github.fpqc.doxa.epubreader

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.LocatorConverter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun rememberBookmarkPlacement(
    context: Context, annotations: AnnotationSession, epub: EpubBook, converter: LocatorConverter, viewport: EpubViewport,
): EpubBookmarkPlacement {
    val paginator = viewport.paginator
    val book = paginator as? BookPaginator
    val index = remember(annotations, paginator) {
        EpubBookmarkIndex(annotations, book?.bookmarkStarts, viewport.spreads())
    }
    val ready by remember(index) { hasPages { book?.totalPageCount ?: 0 } }
    LaunchedEffect(index, index.bookmarks, ready) {
        if (book != null && book.totalPageCount > 0) {
            index.resolve(
                fromCfi = { converter.getLocatorFromCfi(epub, it.chapterIndex, it.cfi) },
                chapterPage = book::resolveChapterPage,
            )
        }
    }
    return remember(index, epub, converter, context) { EpubBookmarkPlacement(index, epub, converter, context) }
}

/** The ribbon and toolbar share page targets. Only vertical adds wait for a CFI. */
internal class EpubBookmarkPlacement(
    val index: EpubBookmarkIndex,
    private val epub: EpubBook,
    private val converter: LocatorConverter,
    private val context: Context,
) {
    private fun BookPaginator.target(chapter: Int, page: Int): EpubBookmarkPage {
        val blocks = getPageContent(page)?.content.orEmpty()
        return EpubBookmarkPage(
            chapter = chapter,
            title = epub.chapters.getOrNull(chapter)?.title ?: context.getString(R.string.unknown_chapter),
            page = page,
            firstPage = chapterStartPageIndices[chapter],
            pageCount = chapterPageCounts[chapter],
            blocks = blocks,
        )
    }

    fun toggleSpread(viewport: EpubViewport, spread: Int) {
        val book = viewport.paginator as? BookPaginator ?: return
        index.toggleSpread(spread, book.totalPageCount, viewport.isTwoPageSpread) { page ->
            book.findChapterIndexForPage(page)?.let { chapter -> book.target(chapter, page) }
        }
    }

    fun toggleVertical(viewport: EpubViewport, existing: Bookmark?, scope: CoroutineScope) {
        if (existing != null) return index.delete(existing)
        val book = viewport.paginator as? BookPaginator ?: return
        val locator = viewport.currentNativeVerticalLocator() ?: return
        // Capture both the locator and page metadata before dispatch, even when resolution stalls.
        val tapped = book.target(locator.chapterIndex, viewport.verticalBookmarkPage())
        scope.launch {
            index.addVertical(locator, tapped) { converter.getCfiFromLocator(epub, it) }
        }
    }

    class Control(val selected: Boolean, val toggle: () -> Unit)

    @Composable
    fun control(state: EpubRenderState, viewport: EpubViewport): Control {
        return when (viewport.currentRenderMode) {
            RenderMode.VERTICAL_SCROLL -> {
                val scope = key(index) { rememberCoroutineScope() }
                val marked by remember(
                    index, state.nativeVerticalLocationState, state.nativeVerticalCurrentPageState,
                    state.layoutSession.paginatorState, state.lastKnownLocatorState,
                ) {
                    index.verticalMark(
                        state.nativeVerticalLocationState, state.nativeVerticalCurrentPageState,
                        viewport::currentNativeVerticalLocator,
                    )
                }
                Control(marked != null) { toggleVertical(viewport, marked, scope) }
            }
            RenderMode.PAGINATED -> {
                val pager = viewport.paginatedPagerState
                val paired = viewport.isTwoPageSpread
                val selected by remember(index, pager, paired) {
                    derivedStateOf { index.onSpread(pager.currentPage, viewport.totalBookPageCount(), paired) != null }
                }
                Control(selected) { toggleSpread(viewport, pager.currentPage) }
            }
        }
    }
}
