package com.aryan.reader

import com.aryan.reader.data.RecentFileItem
import com.aryan.reader.paginatedreader.Locator

/** The nullable CFI travels with the numeric locator in Room and sync records.
 * Tag it even for paginated saves with no CFI. Verify all three fields so a
 * partially merged record cannot give an old section number a new meaning.
 * This identifies original-file block positions, not full-text offsets. */
internal data class SourceResume(val locator: Locator, val cfi: String?) {
    private fun prefix() =
        "doxa:source-block:1:${locator.chapterIndex}:${locator.blockIndex}:${locator.charOffset}:"

    fun encode(): String = prefix() + cfi.orEmpty()

    companion object {
        fun read(item: RecentFileItem?): SourceResume? {
            val raw = item?.lastPositionCfi ?: return null
            val position = Locator(item.lastChapterIndex ?: return null,
                item.locatorBlockIndex ?: return null, item.locatorCharOffset ?: return null)
            val prefix = SourceResume(position, null).prefix()
            if (!raw.startsWith(prefix)) return null
            return SourceResume(position, raw.substring(prefix.length).ifEmpty { null })
        }
    }
}
