package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.ContentBlock
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.TextContentBlock
import io.github.fpqc.doxa.shared.AnnotationIds

/** Page metadata is a display hint. The source locator is the permanent bookmark. */
internal class EpubBookmarkPage(
    private val chapter: Int,
    private val title: String,
    private val page: Int,
    private val firstPage: Int?,
    private val pageCount: Int?,
    private val blocks: List<ContentBlock>,
) {
    fun paginated(): Bookmark? {
        val block = blocks.firstOrNull { it is TextContentBlock && it.cfi != null }
            ?: blocks.firstOrNull { it.cfi != null } ?: return null
        val base = block.cfi ?: return null
        val text = block as? TextContentBlock
        val offset = text?.startCharOffsetInSource ?: 0
        return create(
            Locator(chapter, block.blockIndex, offset),
            if (offset > 0) "$base:$offset" else base,
            text?.content?.text.orEmpty().take(150),
        )
    }

    fun vertical(locator: Locator, cfi: String?): Bookmark {
        // An exact image match uses the chapter title, even when another paragraph is visible.
        val block = blocks.firstOrNull {
            it is TextContentBlock && it.blockIndex == locator.blockIndex && it.cfi != null
        } ?: blocks.firstOrNull { it.blockIndex == locator.blockIndex && it.cfi != null }
            ?: blocks.firstOrNull { it is TextContentBlock && it.cfi != null }
        return create(
            locator,
            cfi ?: "android-locator:${locator.chapterIndex}:${locator.blockIndex}:${locator.charOffset}",
            (block as? TextContentBlock)?.content?.text?.take(150) ?: title,
        )
    }

    private fun create(locator: Locator, cfi: String, snippet: String): Bookmark {
        val identity = AnnotationIds.create()
        return Bookmark(
            identity = identity,
            createdAtMillis = identity.createdAtMillis,
            cfi = cfi,
            locator = locator.toEpubJumpLocator(cfiOverride = cfi),
            chapterTitle = title,
            snippet = snippet,
            pageInChapter = firstPage?.let { page - it + 1 },
            totalPagesInChapter = pageCount,
            chapterIndex = chapter,
        )
    }
}
