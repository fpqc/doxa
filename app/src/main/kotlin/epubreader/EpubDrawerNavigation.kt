package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.epub.EpubChapter
import io.github.fpqc.doxa.epub.EpubTocEntry
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator

/** The shared drawer returns an index in its input list, even after filtering or collapsing. */
internal class DrawerContents(published: List<EpubTocEntry>, private val chapters: List<EpubChapter>) {
    private val indices = if (published.isEmpty()) chapters.indices.filter { chapters[it].isInToc } else null
    val rows = indices?.map { index ->
        val file = chapters[index]
        EpubTocEntry(file.title, file.absPath, null, file.depth)
    } ?: published

    fun fallbackChapter(row: Int): Int? = indices?.getOrNull(row)

    fun active(chapter: Int, fragment: String?): Int? {
        indices?.let { return it.indexOf(chapter).takeIf { row -> row >= 0 } }
        val path = chapters.getOrNull(chapter)?.absPath ?: return null
        return rows.indexOfFirst { it.absolutePath == path && it.fragmentId == fragment }.takeIf { it >= 0 }
            ?: rows.indexOfFirst { it.absolutePath == path }.takeIf { it >= 0 }
    }
}

internal data class DrawerLanding(val page: Int, val locator: Locator?, val chapterStart: Boolean)

internal suspend fun BookPaginator.drawerChapter(index: Int, mode: RenderMode): DrawerLanding? {
    val page = findStableChapterStartPage(index) ?: return null
    val start = Locator(index, 0, 0)
    val locator = if (mode == RenderMode.VERTICAL_SCROLL) getLocatorForPage(page) ?: start else start
    return DrawerLanding(page, locator, chapterStart = true)
}

internal suspend fun BookPaginator.drawerImage(image: EpubReaderImageReference, mode: RenderMode): DrawerLanding? {
    val index = image.chapterIndex
    val hit = findStablePageForImageSource(index, image.sourcePath, image.elementId, image.ordinalInChapter)
    if (hit != null) return DrawerLanding(hit.first, hit.second, chapterStart = false)
    val page = findStableChapterStartPage(index) ?: return null
    // A vertical image miss requests a page scroll, not a text scroll.
    return DrawerLanding(page, if (mode == RenderMode.PAGINATED) Locator(index, 0, 0) else null, chapterStart = true)
}
