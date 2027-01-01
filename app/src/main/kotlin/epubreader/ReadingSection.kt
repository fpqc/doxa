package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import kotlinx.coroutines.flow.collectLatest

internal data class ReadingSection(
    val section: ReaderSection? = null,
    val fragment: String? = section?.marker?.entry?.fragmentId,
)

/** The drawer, caption, and page readout follow the same settled section. Only a
 * document without a source projection looks up chapter-local fragments. */
@Composable
internal fun EpubViewport.readingSection(epub: EpubBook, replacementSignature: String): ReadingSection {
    val book = paginator as? BookPaginator ?: return ReadingSection()
    val vertical = currentRenderMode == RenderMode.VERTICAL_SCROLL
    if (book.layoutSources == null) {
        if (vertical || !layout.initialized) return ReadingSection()
        return androidx.compose.runtime.key(book, replacementSignature, isTwoPageSpread) {
            val current by produceState(ReadingSection(), paginatedPagerState) {
                val anchors = epub.tableOfContents.groupBy { it.absolutePath }
                snapshotFlow { currentSpreadFirstBookPage() }.collect { page ->
                    val chapter = book.findChapterIndexForPage(page)
                    val path = chapter?.let { epub.chapters.getOrNull(it)?.absPath }
                    val relevant = path?.let { anchors[it] }?.mapNotNull { it.fragmentId }
                    value = ReadingSection(fragment = if (relevant.isNullOrEmpty()) null
                        else book.getActiveAnchorForPage(page, relevant))
                }
            }
            current
        }
    }

    return androidx.compose.runtime.key(book, vertical, isTwoPageSpread) {
        val current by produceState(ReadingSection(), layout.initialized, paginatedPagerState) {
            val sections = ReaderSections(book)
            snapshotFlow {
                val page = if (vertical) nativeVerticalCurrentPage else spreadToBookPage(paginatedPagerState.settledPage)
                val locator = if (vertical) verticalScrollRequests.nativeEntry?.position ?: currentNativeVerticalLocator() else null
                Triple(page to locator, sectionJump, book.totalPageCount)
            }.collectLatest { (position, jump, count) ->
                val (page, source) = position
                if (count <= 0) return@collectLatest
                if (!vertical && jump != null && page != jump.first) {
                    sectionJump = null
                    return@collectLatest
                }
                val at = source ?: book.getLocatorForPage(page) ?: return@collectLatest
                value = ReadingSection(sections.at(at, jump?.second))
            }
        }
        current
    }
}
