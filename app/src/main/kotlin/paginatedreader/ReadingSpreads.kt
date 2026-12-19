package io.github.fpqc.doxa.paginatedreader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select

/**
 * Pages emitted by the opening document only. Keep them separate from completed
 * cache entries. A block may run over several pages, so require the exact range.
 */
internal class OpeningPages(val target: Locator, private val lookahead: Int) {
    private val pages = ArrayList<Page>()
    private var match = -1
    val ready = CompletableDeferred<Int>()

    @Synchronized
    fun append(page: Page) {
        if (match < 0 && flattenTextContentBlocksForSharedNavigation(page.content).any {
                it.blockIndex == target.blockIndex &&
                    target.charOffset - it.startCharOffsetInSource in it.content.text.indices
            }) match = pages.size
        pages.add(page)
        if (match >= 0 && pages.size > match + lookahead) ready.complete(match)
    }

    @Synchronized fun page(index: Int) = pages.getOrNull(index)
    @Synchronized fun size() = pages.size
    @Synchronized fun clear() = pages.clear()
}

/**
 * A spread is a group of consecutive book pages relative to an origin.
 * Moving the origin along with prefix corrections preserves both visible pages.
 * Once idle, discard whole spreads of displacement in one pager remeasure.
 * A remaining -1 means the first spread has just one real page.
 */
internal class ReadingSpreads {
    var origin by mutableIntStateOf(0)
        private set
    private var anchor = -1
    val active get() = anchor >= 0

    fun attach(document: Int) { anchor = document }
    fun correct(document: Int, delta: Int) {
        if (document < anchor) origin += delta
    }

    fun settle(spread: Int, paired: Boolean): Int {
        val width = if (paired) 2 else 1
        val aligned = if (paired && origin % 2 != 0) -1 else 0
        val result = spread + (origin - aligned) / width
        origin = aligned
        return result.coerceAtLeast(0)
    }

    fun retarget(document: Int) {
        anchor = document
        origin = 0
    }

    fun spreadCount(totalBookPages: Int, isTwoPageSpread: Boolean) =
        EpubPageSpread.spreadCount((totalBookPages - origin).coerceAtLeast(0), isTwoPageSpread)

    fun spreadToBookPage(spreadIndex: Int, totalBookPages: Int, isTwoPageSpread: Boolean) =
        (spreadIndex * (if (isTwoPageSpread) 2 else 1) + origin).coerceIn(0, (totalBookPages - 1).coerceAtLeast(0))

    fun bookPageToSpread(bookPage: Int, totalBookPages: Int, isTwoPageSpread: Boolean) =
        EpubPageSpread.bookPageToSpread(bookPage - origin, totalBookPages - origin, isTwoPageSpread)

    fun visibleBookPages(spreadIndex: Int, totalBookPages: Int, isTwoPageSpread: Boolean): List<Int> {
        val width = if (isTwoPageSpread) 2 else 1
        val first = spreadIndex * width + origin
        return (first until first + width).filter { it in 0 until totalBookPages }
    }

    fun visibleBookPagesForDisplay(
        spreadIndex: Int, totalBookPages: Int, isTwoPageSpread: Boolean, isRightToLeft: Boolean
    ) = visibleBookPages(spreadIndex, totalBookPages, isTwoPageSpread).let {
        if (isRightToLeft) it.asReversed() else it
    }
}

// A cache hit and mixed writing modes use the completed document. In a normal
// horizontal source the page callback can win while the worker continues.
internal suspend fun BookPaginator.readablePage(target: Locator, paired: Boolean): Int? = coroutineScope {
    val file = target.chapterIndex
    val preceding = async { if (file > 0) ensureChapterPaginated(file - 1) }
    val pending = opening?.takeIf { it.target == target }
    val complete = layoutAsync(file)
    val local = if (pending == null) null else select<Int?> {
        pending.ready.onAwait { it }
        complete.onAwait { null }
    }
    preceding.await()
    val page = local ?: resolveChapterPage(target) ?: return@coroutineScope null
    val wanted = page + if (paired) 4 else 2
    val available = if (local != null && !complete.isCompleted) pending!!.size() else complete.await()?.size ?: 0
    var needed = wanted - available
    var next = file + 1
    while (needed > 0 && next < sourceCount) {
        needed -= ensureChapterPaginated(next++)?.size ?: break
    }
    if (local != null) reserveOpening(file, available)
    spreads.attach(file)
    (chapterStartPageIndices[file] ?: return@coroutineScope null) + page
}
