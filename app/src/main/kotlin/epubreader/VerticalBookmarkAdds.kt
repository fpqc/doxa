package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.Locator
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Main-thread additions for one reader layout. Distinct taps may resolve out of order. */
internal class VerticalBookmarkAdds(private val session: AnnotationSession) {
    private val pending = mutableSetOf<Locator>()

    suspend fun add(
        locator: Locator,
        page: EpubBookmarkPage,
        resolve: suspend (Locator) -> String?,
    ): Bookmark? {
        if (!pending.add(locator)) return null
        try {
            val cfi = resolve(locator)
            currentCoroutineContext().ensureActive()
            // A second tap, a restored bookmark, or a drawer edit can precede the CFI.
            val live = session.bookmarks
            if (live.any { it.locator.toAndroidLocatorOrNull() == locator }) return null
            val mark = page.vertical(locator, cfi)
            session.bookmarks = live + mark
            session.capture()
            return mark
        } finally {
            pending.remove(locator)
        }
    }
}
