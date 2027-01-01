package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.SourceResume
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.search.SharedLibrarySearchDeepLink
import io.github.fpqc.doxa.shared.search.navigationQuote
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class EpubLibraryReturn(val chapter: Int, val origin: ReaderLocator)

/**
 * The reader opened at the hit. Resolve the saved position before consuming the request.
 * A replaced paginator must leave it available for the next effect. A replaced reader
 * must leave both the newer request and its history alone.
 */
internal suspend fun SharedLibrarySearchDeepLink.enterEpubSearch(
    readerOpenId: Long,
    openingChapter: Int?,
    book: BookPaginator?,
    restore: suspend (Locator) -> Locator,
    consume: (Long, SharedLibrarySearchDeepLink) -> Boolean,
    enter: (EpubLibraryReturn?) -> Unit,
) {
    val chapter = openingChapter ?: hit.chapterIndex
    val origin = epubOrigin
    val back = if (chapter != null && origin != null) {
        val point = SourceResume.seed(origin.toAndroidLocatorOrNull(), origin.cfi)
        val saved = if (point == null) origin.librarySearchOrigin(restore) else {
            if (book == null) return
            book.layoutSources?.resolve(point, nearest = true)?.toEpubJumpLocator(origin.pageIndex)
        }
        saved?.let { EpubLibraryReturn(chapter, it) }
    } else null

    currentCoroutineContext().ensureActive()
    // Consuming removes the effect key. Publish synchronously, with query work owned by the session.
    if (consume(readerOpenId, this)) enter(back)
}

internal fun EpubSearchSession.openLibrarySearch(
    link: SharedLibrarySearchDeepLink,
    current: ReaderLocator?,
    page: EpubOverviewReturn?,
) {
    pendingRestore = null
    open(current, page, focus = false)
    draft = link.query
    submit(link.hit.navigationQuote(), link.hit.chapterIndex)
}
