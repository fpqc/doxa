package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.structuralEqualityPolicy
import io.github.fpqc.doxa.paginatedreader.BookmarkPageStarts
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.NativeVerticalLocation
import io.github.fpqc.doxa.paginatedreader.ReadingSpreads
import io.github.fpqc.doxa.shared.EpubBlockPosition
import io.github.fpqc.doxa.shared.EpubVisibleTextRange
import io.github.fpqc.doxa.shared.findEpubBookmarkForLocation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** One paginator's lookup. AnnotationSession alone owns the marks that survive reflow. */
internal class EpubBookmarkIndex(
    private val session: AnnotationSession,
    private val starts: BookmarkPageStarts?,
    private val spreads: ReadingSpreads,
) {
    private class Slot(val locator: Locator?, val offset: Int?)
    private val slots = mutableStateMapOf<String, Slot>()
    private val additions = VerticalBookmarkAdds(session)
    val bookmarks get() = session.bookmarks

    // A pair of opposing corrections can move a chapter while the book length stays fixed.
    val pages by derivedStateOf(structuralEqualityPolicy()) {
        buildMap {
            for (mark in bookmarks) {
                val offset = slots[mark.locationKey]?.offset ?: continue
                val page = starts?.page(mark.chapterIndex, offset) ?: continue
                put(mark.locationKey, page)
            }
        }
    }

    suspend fun resolve(
        fromCfi: suspend (Bookmark) -> Locator?,
        chapterPage: suspend (Locator) -> Int?,
    ) = coroutineScope {
        val active = bookmarks.mapTo(mutableSetOf()) { it.locationKey }
        slots.keys.retainAll(active)
        for (mark in bookmarks) {
            val key = mark.locationKey
            val known = slots[key]
            if (known?.offset != null && known.locator != null) continue
            val request = Slot(known?.locator, known?.offset)
            slots[key] = request
            launch {
                val point = request.locator ?: mark.locator.toAndroidLocatorOrNull()
                    ?: androidLocatorCfiToLocator(mark.cfi) ?: fromCfi(mark) ?: return@launch
                ensureActive()
                if (slots[key] !== request) return@launch
                // Vertical matching needs the point even while its page is still paginating.
                val pending = Slot(point, request.offset)
                slots[key] = pending
                val offset = chapterPage(point) ?: return@launch
                ensureActive()
                if (slots[key] === pending) slots[key] = Slot(point, offset)
            }
        }
    }

    private fun edit(next: Set<Bookmark>) {
        session.bookmarks = next
        session.capture()
    }

    fun delete(mark: Bookmark) {
        slots.remove(mark.locationKey)
        edit(bookmarks.filterNotTo(linkedSetOf()) { it.locationKey == mark.locationKey })
    }

    fun rename(mark: Bookmark, label: String) {
        edit(bookmarks.mapTo(linkedSetOf()) { if (it.locationKey == mark.locationKey) it.copy(label = label) else it })
    }

    fun recent(limit: Int, origin: Int?, count: Int, paired: Boolean) =
        recentEpubBookmarkPages(bookmarks, pages, limit, origin) { spreads.bookPageToSpread(it, count, paired) }

    fun onSpread(spread: Int, count: Int, paired: Boolean): Bookmark? {
        if (bookmarks.isEmpty()) return null
        val visible = spreads.visibleBookPages(spread, count, paired)
        return bookmarks.firstOrNull { pages[it.locationKey] in visible }
    }

    fun toggleSpread(spread: Int, count: Int, paired: Boolean, page: (Int) -> EpubBookmarkPage?) {
        onSpread(spread, count, paired)?.let { return delete(it) }
        val mark = page(spreads.spreadToBookPage(spread, count, paired))?.paginated() ?: return
        slots[mark.locationKey] = Slot(mark.locator.toAndroidLocatorOrNull(), mark.pageInChapter?.minus(1))
        edit(bookmarks + mark)
    }

    suspend fun addVertical(locator: Locator, page: EpubBookmarkPage, resolve: suspend (Locator) -> String?) {
        val mark = additions.add(locator, page, resolve) ?: return
        slots[mark.locationKey] = Slot(locator, mark.pageInChapter?.minus(1))
    }

    // Observe a change of bookmark, not every scroll offset. The tap reads the same
    // live result even if the viewport moved after the button was composed.
    fun verticalMark(location: State<NativeVerticalLocation?>, page: State<Int>, point: () -> Locator?) =
        derivedStateOf(structuralEqualityPolicy()) {
            if (bookmarks.isEmpty()) null else atViewport(location.value, point(), page.value)
        }

    fun atViewport(location: NativeVerticalLocation?, point: Locator?, page: Int): Bookmark? {
        if (bookmarks.isEmpty()) return null
        fun Locator.position() = EpubBlockPosition(chapterIndex, blockIndex, charOffset)
        return findEpubBookmarkForLocation(
            bookmarks = bookmarks,
            visibleRanges = location?.visibleTextRanges.orEmpty().map {
                EpubVisibleTextRange(it.chapterIndex, it.blockIndex, it.startCharOffset, it.endCharOffset)
            },
            currentPosition = point?.position(),
            currentPage = page,
            cfi = { it.locationKey },
            positionForCfi = { slots[it]?.locator?.position() },
            pageForCfi = pages::get,
        )
    }
}
