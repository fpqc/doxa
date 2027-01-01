package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.data.CapturedPosition
import io.github.fpqc.doxa.paginatedreader.data.LayoutSources

/** Main-thread book session. The current surface must finish its own scroll
 * before a viewport observation can replace the previous durable position. */
internal class SourceLanding(private var seed: SourcePoint?, private var pdfPage: Int? = null) {
    private var previous: CapturedPosition? = null
    private var active: LayoutSources? = null
    // A page can start well before the requested character. Until a real
    // page turn, a second resize must use the same authored character.
    private var pageHead: Locator? = null
    private var pinned: SourcePoint? = null
    private var ready = false
    var revision = 0L
        private set

    fun leave(locator: Locator?) {
        if (ready && locator != null) previous = capture(locator)
        pinned = null
        pageHead = null
        ready = false
        revision++
    }

    fun attach(layout: LayoutSources?, last: Locator?, freshPager: Boolean = false) {
        // A new paginated book has no restore scroll. Only its initial
        // attachment can bypass Destination.complete, never a later reflow.
        val first = revision == 0L && seed == null && pdfPage == null && last == null
        if (layout !== active) leave(last)
        active = layout
        if (freshPager && first) ready = true
    }

    fun observe(locator: Locator) {
        if (ready && pageHead != locator) pinned = null
    }

    fun capture(locator: Locator): CapturedPosition? =
        if (ready) active?.let { CapturedPosition(it, locator, pinned.takeIf { pageHead == locator }) } else null

    val accepting get() = ready

    suspend fun destination(layout: LayoutSources?, fallback: Locator?): Destination? {
        if (layout !== active) return null
        val request = ++revision
        val point = seed ?: previous?.point() ?: pdfPage?.let { io.github.fpqc.doxa.pdf.textViewPoint(layout, it) }
        val resolved = if (point != null) layout?.resolve(point, nearest = true) else null
        if (request != revision) return null
        val needsPoint = point != null || previous != null
        timber.log.Timber.tag("POS_DIAG").d("Landing request=%d prior=%s point=%s resolved=%s fallback=%s",
            request, previous?.locator, point, resolved, fallback)
        return Destination(request, if (needsPoint) resolved else fallback, !needsPoint || resolved != null, point)
    }

    inner class Destination(
        private val request: Long, val locator: Locator?, private val resolved: Boolean, private val point: SourcePoint?
    ) {
        val current get() = request == revision

        fun complete(head: Locator? = null): Boolean {
            if (!current || !resolved) return false
            pageHead = head
            pinned = point
            previous = null
            seed = null
            pdfPage = null
            ready = true
            return true
        }
    }
}

@Composable
internal fun SourceLanding.percentage(locator: Locator?, last: Boolean): String? {
    val position = locator?.let(::capture) ?: return null
    return key(position, last) {
        produceState<String?>(null, position, last) {
            val point = position.point() ?: return@produceState
            val percent = position.layout.progress(point, last) ?: return@produceState
            value = "%.1f%%".format(kotlin.math.floor(percent.toDouble() * 10) / 10)
        }.value
    }
}
