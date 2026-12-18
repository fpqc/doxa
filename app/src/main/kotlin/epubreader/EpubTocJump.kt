package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.EpubTocEntry
import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.reader.MobileEpubTocChapterRef
import io.github.fpqc.doxa.shared.reader.mobileEpubTocFallbackRows
import io.github.fpqc.doxa.shared.reader.resolveMobileEpubTocChapterIndex
import kotlinx.coroutines.CancellationException
import timber.log.Timber

/** Only a missing document permits a different row. A missing anchor stays in its document. */
internal fun EpubBook.tocJump(index: Int): EpubTocJump? {
    val requested = tableOfContents.getOrNull(index) ?: return null
    val refs = chapters.map { MobileEpubTocChapterRef(it.absPath) }
    fun resolve(row: EpubTocEntry): EpubTocJump? {
        val chapter = resolveMobileEpubTocChapterIndex(refs, row.absolutePath, row.fragmentId)
        return if (chapter < 0) null else EpubTocJump(chapter, row)
    }
    resolve(requested)?.let { return it }
    for (candidate in mobileEpubTocFallbackRows(tableOfContents, index) { it.depth }) {
        val fallback = resolve(tableOfContents[candidate]) ?: continue
        Timber.tag("TOC_NAV_DEBUG").w("Missing TOC document for '%s', using '%s'", requested.label, fallback.row.label)
        return fallback
    }
    Timber.tag("TOC_NAV_DEBUG").w("No document for TOC row '%s' (%s)", requested.label, requested.absolutePath)
    return null
}

internal data class EpubTocJump(val chapter: Int, val row: EpubTocEntry) {
    // Retain the logical marker even when multiple sections land on the same page.
    data class Anchor(val marker: SourcePoint?, val exact: Locator?)
    data class Landing(val page: Int, val locator: Locator?)

    suspend fun anchor(book: BookPaginator): Anchor {
        val source = book.layoutSources ?: return Anchor(null, null)
        val marker = try {
            source.toc().target(row.absolutePath, row.fragmentId)?.start
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Timber.w(error, "Section unavailable, trying native anchor")
            null
        }
        return Anchor(marker, marker?.let { source.resolve(it, nearest = true) })
    }

    suspend fun landing(book: BookPaginator, mode: RenderMode, anchor: Anchor): Landing? {
        val fragment = row.fragmentId
        val position = anchor.exact ?: when (mode) {
            RenderMode.VERTICAL_SCROLL -> book.findStableLocatorForAnchor(chapter, fragment)
            RenderMode.PAGINATED -> null
        }
        val page = position?.let { book.findStablePageForLocator(it) }
            ?: book.findStablePageForAnchor(chapter, fragment)
            ?: book.findStableChapterStartPage(chapter)
            ?: return null
        val locator = position ?: book.getLocatorForPage(page)
            ?: if (mode == RenderMode.PAGINATED && fragment == null) Locator(chapter, 0, 0) else null
        return Landing(page, locator)
    }
}
