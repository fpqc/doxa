package io.github.fpqc.doxa

import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.paginatedreader.Locator

/** The nullable CFI travels with the numeric locator in Room and sync records.
 * Tag it even for paginated saves with no CFI. Verify all three fields so a
 * partially merged record cannot give an old section number a new meaning.
 * Source seeds carry a separate namespace. Their numeric fields are checked
 * against the tag and never interpreted as a native block. */
internal data class SourceResume(val locator: Locator, val cfi: String?) {
    private fun prefix() =
        "doxa:source-block:1:${locator.chapterIndex}:${locator.blockIndex}:${locator.charOffset}:"

    fun encode(): String = if (seed(locator, cfi) != null) requireNotNull(cfi) else prefix() + cfi.orEmpty()

    companion object {
        private const val TEXT = "doxa:source-text:1:"

        fun authored(point: io.github.fpqc.doxa.epub.SourcePoint): SourceResume =
            SourceResume(Locator(point.sourceIndex, 0, point.offset), "$TEXT${point.sourceIndex}:${point.offset}")

        fun seed(locator: Locator?, tag: String?): io.github.fpqc.doxa.epub.SourcePoint? {
            if (locator == null || locator.blockIndex != 0 || locator.chapterIndex < 0 || locator.charOffset < 0 ||
                tag != "$TEXT${locator.chapterIndex}:${locator.charOffset}") return null
            return io.github.fpqc.doxa.epub.SourcePoint(locator.chapterIndex, locator.charOffset)
        }

        fun read(item: RecentFileItem?): SourceResume? {
            val raw = item?.lastPositionCfi ?: return null
            val position = Locator(item.lastChapterIndex ?: return null,
                item.locatorBlockIndex ?: return null, item.locatorCharOffset ?: return null)
            if (raw.startsWith(TEXT)) return seed(position, raw)?.let(::authored)
            val prefix = SourceResume(position, null).prefix()
            if (!raw.startsWith(prefix)) return null
            return SourceResume(position, raw.substring(prefix.length).ifEmpty { null })
        }
    }
}
