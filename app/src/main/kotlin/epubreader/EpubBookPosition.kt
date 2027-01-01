package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.mutableStateOf
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.data.CapturedPosition
import timber.log.Timber

/** The book owns the last locator and emitted writes across mode and layout changes.
 * The layout consulted for each write must still be accepting observations. */
internal class EpubBookPosition(
    initial: Locator?,
    initialCfi: String?,
    private val progress: EpubBookProgress,
    private val save: (Locator, String?, Float, CapturedPosition?) -> Unit,
) {
    val locator = mutableStateOf(initial)
    private val writes = EpubPositionWrites(initial, initialCfi)

    fun emit(layout: EpubLayoutSession, point: Locator, cfi: String?, percent: Float) {
        if (!layout.landing.accepting) return
        writes.record(point, cfi)
        save(point, cfi, percent, layout.landing.capture(point))
    }

    suspend inline fun resolve(
        layout: EpubLayoutSession, point: Locator, cfi: String?, textOffset: () -> Int?,
    ) {
        val producer = layout.paginator
        val revision = layout.landing.revision
        val offset = textOffset() ?: 0
        if (producer !== layout.paginator || revision != layout.landing.revision || !layout.landing.accepting) return
        locator.value = point
        emit(layout, point, cfi, progress.locator(point.chapterIndex, offset))
    }

    fun flush(layout: EpubLayoutSession, point: Locator?, reason: String) {
        val pending = writes.pendingFlush(point) ?: return
        val percent = progress.locator(pending.locator.chapterIndex, pending.locator.charOffset)
        Timber.tag("EpubPosition").d("flush reason=%s locator=%s progress=%s", reason, point, percent)
        emit(layout, pending.locator, pending.cfi, percent)
    }

    fun observePage(layout: EpubLayoutSession, source: BookPaginator, page: Int) {
        if (source !== layout.paginator || !layout.initialized || !layout.landing.accepting) return
        val head = source.getLocatorForPage(page) ?: return
        layout.landing.observe(head)
        locator.value = head
    }

    fun savePage(layout: EpubLayoutSession, page: Int, lastSpread: Boolean): Boolean {
        if (!layout.landing.accepting) return false
        val position = progress.pagedPosition(layout.paginator as? BookPaginator, page, lastSpread)
        if (position?.percent == null) return false
        locator.value = position.locator
        emit(layout, position.locator, null, position.percent)
        return true
    }
}
