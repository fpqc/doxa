package io.github.fpqc.doxa.paginatedreader

internal data class TextRangeIndex(
    val pageInChapter: Int,
    val blockIndex: Int,
    val startOffset: Int,
    val endOffset: Int
)

/** A caret can sit just past the last character. A continuation on the next
 * page at the same offset takes precedence over the preceding line. */
internal fun List<TextRangeIndex>.pageForTextPosition(locator: Locator): Int? {
    var preceding: Int? = null
    for (range in this) {
        if (range.blockIndex != locator.blockIndex) continue
        if (locator.charOffset in range.startOffset until range.endOffset) return range.pageInChapter
        if (locator.charOffset == range.endOffset) {
            if (range.startOffset == range.endOffset) return range.pageInChapter
            preceding = range.pageInChapter
        }
    }
    return preceding
}
