package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.epub.EpubChapter
import io.github.fpqc.doxa.epub.plainTextCharacterCount
import io.github.fpqc.doxa.shared.reader.mobileEpubChapterScrollFraction
import io.github.fpqc.doxa.shared.reader.mobileEpubCharacterDisplayProgress
import io.github.fpqc.doxa.shared.reader.mobileEpubCharacterProgress

/** Immutable chapter offsets for one book. The final entry is the total character count. */
internal class EpubBookProgress(chapters: List<EpubChapter>) {
    private val starts = LongArray(chapters.size + 1).also { offsets ->
        chapters.forEachIndexed { index, chapter ->
            offsets[index + 1] = offsets[index] + chapter.plainTextCharacterCount()
        }
    }
    val total: Long get() = starts.last()
    private val lastChapter get() = starts.lastIndex - 1

    private fun before(chapter: Int) = starts[chapter.coerceIn(0, starts.lastIndex)]

    fun length(chapter: Int): Long =
        if (chapter in 0..lastChapter) starts[chapter + 1] - starts[chapter] else 0L

    fun locator(chapter: Int, offset: Int): Float {
        val size = length(chapter)
        val bounded = offset.toLong().coerceIn(0L, size)
        return page(chapter, bounded, chapter == lastChapter && size > 0 && bounded == size)
    }

    fun nativePage(chapter: Int, pageOffset: Long, locatorOffset: Int, lastPage: Boolean): Float {
        val limit = if (chapter in 0..lastChapter) length(chapter) else Long.MAX_VALUE
        val offset = locatorOffset.toLong().coerceIn(0L, limit)
        return page(chapter, maxOf(pageOffset, offset), lastPage)
    }

    fun page(chapter: Int, offset: Long, atEnd: Boolean): Float =
        mobileEpubCharacterProgress(total, before(chapter), offset, atEnd)

    // Persist full precision. Only the footer uses the shared one-decimal display rule.
    fun display(chapter: Int, offset: Long, lastPage: Boolean): Double =
        mobileEpubCharacterDisplayProgress(total, before(chapter), offset, lastPage)
}
