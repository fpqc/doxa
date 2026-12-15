package com.aryan.reader.epubreader

import com.aryan.reader.epub.EpubChapter
import com.aryan.reader.epub.plainTextCharacterCount
import com.aryan.reader.shared.reader.mobileEpubChapterScrollFraction
import com.aryan.reader.shared.reader.mobileEpubCharacterDisplayProgress
import com.aryan.reader.shared.reader.mobileEpubCharacterProgress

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

    fun web(chapter: Int, scrollY: Int, scrollHeight: Int, clientHeight: Int): Float {
        val fraction = mobileEpubChapterScrollFraction(scrollY, scrollHeight, clientHeight)
        val atEnd = chapter == lastChapter && scrollY + clientHeight >= scrollHeight - 2
        return page(chapter, (fraction * length(chapter)).toLong(), atEnd)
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
