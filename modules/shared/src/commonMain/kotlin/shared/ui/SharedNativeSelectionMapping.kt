package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextDecoration
import io.github.fpqc.doxa.paginatedreader.EpubChapterTextIndex
import io.github.fpqc.doxa.paginatedreader.ReaderCfiPoint
import io.github.fpqc.doxa.paginatedreader.SemanticTextBlock
import io.github.fpqc.doxa.paginatedreader.readerCfiPathStrictlyBetween
import io.github.fpqc.doxa.paginatedreader.readerCfiPointOrNull
import io.github.fpqc.doxa.shared.HighlightStyle
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.UserHighlight
import io.github.fpqc.doxa.shared.reader.ReaderPage
import io.github.fpqc.doxa.shared.reader.logSharedReaderDiagnostic
import kotlin.math.abs

/**
 * The highlights this page shows, and — when [chapterTextIndex] is given — decided by the same
 * resolver the painters use.
 *
 * Scoping and painting have to agree, or a highlight appears on a page it cannot paint on. When the
 * index is available the question "does this page show it" becomes "does this page own a block the
 * highlight resolved to", which is exactly what the painter asks, so the two cannot disagree and a
 * repeated sentence cannot appear on every page holding a copy of it. Without the index the older
 * locator rules apply, which is the path desktop still takes.
 */
internal fun List<UserHighlight>.visibleInPage(
    page: ReaderPage,
    chapterTextIndex: EpubChapterTextIndex? = null
): List<UserHighlight> {
    return filter { highlight ->
        val locator = highlight.locator.withFallbacks(
            chapterIndex = highlight.chapterIndex,
            cfi = highlight.cfi,
            textQuote = highlight.text
        )
        if ((locator.chapterIndex ?: highlight.chapterIndex) != page.chapterIndex) return@filter false
        if (chapterTextIndex == null) {
            page.containsNativeHighlightLocator(locator, highlight.cfi)
        } else {
            page.ownsResolvedHighlight(highlight, chapterTextIndex, locator, highlight.cfi)
        }
    }
}

/**
 * Whether a block on this page holds part of [highlight]'s resolved location.
 *
 * A page the paginator could not split into blocks has no block to own anything, so it falls back to
 * the locator rules rather than silently dropping the highlight: those pages paint from their own
 * text, where a per-block decision cannot apply.
 */
private fun ReaderPage.ownsResolvedHighlight(
    highlight: UserHighlight,
    chapterTextIndex: EpubChapterTextIndex,
    locator: ReaderLocator,
    fallbackCfi: String
): Boolean {
    val blocks = semanticBlocks.flattenNativeSemanticBlocks().filterIsInstance<SemanticTextBlock>()
    if (blocks.isEmpty()) return containsNativeHighlightLocator(locator, fallbackCfi)
    return blocks.any { block ->
        chapterTextIndex.rangeInBlockFragment(
            highlight = highlight,
            blockIndex = block.blockIndex,
            blockCfi = block.cfi,
            fragmentSourceStart = block.startCharOffsetInSource,
            fragmentTextLength = block.text.length
        ) != null
    }
}

internal fun ReaderPage.containsNativeHighlightLocator(locator: ReaderLocator, fallbackCfi: String): Boolean {
    if (containsNativeBlockLocator(locator)) return true
    if (containsNativeSourceCfiLocator(locator, fallbackCfi)) return true
    if (locator.hasTextRange) {
        if (locator.hasSharedNativeStructuralScope(fallbackCfi)) return false
        val start = locator.startOffset ?: return false
        val end = locator.endOffset ?: start
        return if (start == end) {
            containsNativeCollapsedOffset(start)
        } else {
            start < endOffset && end > startOffset
        }
    }
    locator.pageIndex?.let { return it == pageIndex }
    val prefix = "desktop:${chapterIndex}:"
    val desktopPageIndex = fallbackCfi
        .takeIf { it.startsWith(prefix) }
        ?.removePrefix(prefix)
        ?.substringBefore(':')
        ?.toIntOrNull()
    return desktopPageIndex != null && desktopPageIndex >= 0 && desktopPageIndex == pageIndex
}

internal fun ReaderPage.containsNativeCollapsedOffset(offset: Int): Boolean {
    return if (startOffset == endOffset) {
        offset == startOffset
    } else {
        offset >= startOffset && offset < endOffset
    }
}

internal fun ReaderPage.containsNativeBlockLocator(locator: ReaderLocator): Boolean {
    val blockIndex = locator.blockIndex ?: return false
    val blocks = semanticBlocks.flattenNativeSemanticBlocks()
    if (blocks.isEmpty()) return false
    val matchingBlocks = blocks.filter { it.blockIndex == blockIndex }
    if (matchingBlocks.isEmpty()) return false
    val charOffset = locator.charOffset ?: return true
    if (!containsNativeCollapsedOffset(charOffset)) return false
    return matchingBlocks.filterIsInstance<SemanticTextBlock>().any { block ->
        val start = block.startCharOffsetInSource
        val end = start + block.text.length
        charOffset in start until end || (block.text.isEmpty() && charOffset == start)
    }
}

internal fun ReaderPage.containsNativeSourceCfiLocator(locator: ReaderLocator, fallbackCfi: String): Boolean {
    val cfi = (locator.cfi?.takeIf { it.isNotBlank() } ?: fallbackCfi)
        .takeIf { it.startsWith("/") || it.contains("|/") }
        ?: return false
    val blocks = semanticBlocks.flattenNativeSemanticBlocks().filterIsInstance<SemanticTextBlock>()
    if (blocks.isEmpty()) return false
    val parts = cfi.split('|').mapNotNull { it.sharedNativeCfiPointOrNull() }
    val startPoint = parts.firstOrNull() ?: return false
    val endPoint = parts.lastOrNull() ?: startPoint
    val quoteLength = locator.textQuote?.length ?: 0
    return blocks.any { block ->
        val blockPath = block.cfi?.substringBefore(':')?.takeIf { it.startsWith("/") } ?: return@any false
        val startMatches = sharedNativeCfiPathsEquivalent(startPoint.path, blockPath)
        val endMatches = sharedNativeCfiPathsEquivalent(endPoint.path, blockPath)
        val isIntermediate = parts.size > 1 &&
            !startMatches &&
            !endMatches &&
            readerCfiPathStrictlyBetween(blockPath, startPoint.path, endPoint.path)
        if (!startMatches && !endMatches && !isIntermediate) return@any false
        val blockStart = block.startCharOffsetInSource
        val blockEnd = blockStart + block.text.length
        val rangeStart = when {
            startMatches -> sharedNativeCfiOffsetToAbsolute(startPoint.offset, blockStart, block.text.length)
            isIntermediate || endMatches -> blockStart
            else -> blockStart
        }
        val rangeEnd = when {
            endMatches && parts.size > 1 -> sharedNativeCfiOffsetToAbsolute(endPoint.offset, blockStart, block.text.length)
            startMatches && parts.size == 1 && quoteLength > 0 ->
                sharedNativeCfiOffsetToAbsolute(startPoint.offset, blockStart, block.text.length) + quoteLength
            startMatches && parts.size == 1 -> sharedNativeCfiOffsetToAbsolute(startPoint.offset, blockStart, block.text.length)
            isIntermediate -> blockEnd
            else -> blockEnd
        }
        if (rangeStart == rangeEnd) {
            containsNativeCollapsedOffset(rangeStart)
        } else {
            minOf(rangeStart, rangeEnd) < endOffset && maxOf(rangeStart, rangeEnd) > startOffset
        }
    }
}

internal fun sharedNativeCfiOffsetToAbsolute(offset: Int, blockStart: Int, textLength: Int): Int {
    val blockEnd = blockStart + textLength
    return when {
        offset in 0..textLength -> blockStart + offset
        offset in blockStart..blockEnd -> offset
        else -> blockStart + offset.coerceIn(0, textLength)
    }
}

internal fun AnnotatedString.Builder.applyHighlightToTextRange(
    highlight: UserHighlight,
    chapterIndex: Int? = null,
    pageIndex: Int? = null,
    blockCfi: String? = null,
    blockIndex: Int? = null,
    blockCharOffset: Int? = null,
    textStartOffset: Int,
    textLength: Int,
    text: String? = null
) {
    fun applyRange(range: SharedNativeReaderTextRange) {
        addStyle(
            style = highlight.nativeSpanStyle(),
            start = range.start,
            end = range.end
        )
        addStringAnnotation(ReaderNativeAnnotationHighlight, highlight.id, range.start, range.end)
    }

    fun logResult(reason: String, range: SharedNativeReaderTextRange?) {
        logNativeHighlightMapResult(
            reason = reason,
            highlight = highlight,
            chapterIndex = chapterIndex,
            pageIndex = pageIndex,
            blockIndex = blockIndex,
            blockCharOffset = blockCharOffset,
            blockCfi = blockCfi,
            textStartOffset = textStartOffset,
            textLength = textLength,
            range = range,
            text = text
        )
    }

    val blockLocatorRange = sharedNativeBlockLocatorHighlightRangeInBlock(
        highlight = highlight,
        blockIndex = blockIndex,
        blockCharOffset = blockCharOffset,
        textLength = textLength,
        text = text
    )
    if (blockLocatorRange != null) {
        logResult("block_locator", blockLocatorRange)
        applyRange(blockLocatorRange)
        return
    }

    val locatorRange = sharedNativeLocatorHighlightRangeInBlock(
        highlight = highlight,
        blockCfi = blockCfi,
        blockIndex = blockIndex,
        textStartOffset = textStartOffset,
        textLength = textLength,
        text = text
    )
    if (locatorRange != null) {
        logResult("locator_offsets", locatorRange)
        applyRange(locatorRange)
        return
    }

    val cfiRange = sharedNativeHighlightRangeInBlock(
        highlight = highlight,
        blockCfi = blockCfi,
        textStartOffset = textStartOffset,
        textLength = textLength,
        text = text
    )
    if (cfiRange != null) {
        logResult("cfi_or_text", cfiRange)
        applyRange(cfiRange)
        return
    }
    if (highlight.locator.hasTextRange) {
        logResult("locator_offsets_miss", null)
        return
    }
    logResult("no_match", null)
}

/**
 * Applies several highlights to one block, resolving each range once.
 *
 * Background highlights are merged before painting so that two translucent highlights of the same
 * colour do not compound where they overlap. Compose resolves span attributes in insertion order, so
 * applying both separately left the shared stretch darker than the rest of the highlight, which reads
 * as a rendering fault rather than as two highlights. Line styles are applied per highlight: they
 * paint a decoration rather than a fill, so overlap is not visible for them.
 *
 * Every highlight's identity is still recorded as an annotation, including across a merged region, so
 * tapping an overlapping stretch still resolves to a highlight.
 */
internal fun AnnotatedString.Builder.applyHighlightsToTextRanges(
    highlights: List<UserHighlight>,
    chapterIndex: Int? = null,
    pageIndex: Int? = null,
    blockCfi: String? = null,
    blockIndex: Int? = null,
    blockCharOffset: Int? = null,
    textStartOffset: Int,
    textLength: Int,
    text: String? = null,
    chapterTextIndex: EpubChapterTextIndex? = null
) {
    if (highlights.isEmpty()) return

    val resolved = highlights.mapNotNull { highlight ->
        sharedNativeHighlightRangeForBlock(
            highlight = highlight,
            blockCfi = blockCfi,
            textStartOffset = textStartOffset,
            textLength = textLength,
            text = text,
            blockIndex = blockIndex,
            blockCharOffset = blockCharOffset,
            chapterTextIndex = chapterTextIndex
        )?.let { highlight to it }
    }
    if (resolved.isEmpty()) return

    // Painting and advertising are separate decisions. A read-aloud band is paint-only: it is drawn
    // like any highlight but never reported as one, because nothing stores it and no highlight list
    // contains its id. Annotating it meant tapping a spoken sentence opened the selection sheet on an
    // id that could not be found — not recolourable, not deletable — and, since the band covered
    // whatever was under it, it could shadow a real highlight there.
    //
    // The plan decides what to fill; the annotations below record who owns each range, which merging
    // does not and must not destroy — two highlights drawn as one fill are still two highlights to
    // tap on.
    val plan = SharedNativeHighlightPaintPlan.build(
        resolved.map { (highlight, range) ->
            PaintableHighlight(highlight, listOf(range.start until range.end))
        }
    )
    for (group in plan.groups) {
        for (range in group.ranges) {
            val span = nativeSpanStyle(color = group.color, style = group.style)
            addStyle(style = span, start = range.first, end = range.last + 1)
        }
    }

    for ((highlight, range) in resolved) {
        if (highlight.isTransientPlaybackBand) continue
        addStringAnnotation(ReaderNativeAnnotationHighlight, highlight.id, range.start, range.end)
    }
}

/**
 * Merges overlapping ranges into the smallest set of disjoint ranges covering the same characters.
 *
 * Ranges that merely touch are left alone: two adjacent highlights stay two spans, so editing or
 * recolouring one never affects the other.
 */
internal fun mergeHighlightRanges(ranges: List<SharedNativeReaderTextRange>): List<SharedNativeReaderTextRange> {
    if (ranges.size < 2) return ranges
    val sorted = ranges.sortedWith(compareBy({ it.start }, { it.end }))
    val merged = mutableListOf<SharedNativeReaderTextRange>()
    for (range in sorted) {
        val last = merged.lastOrNull()
        if (last != null && range.start < last.end) {
            merged[merged.lastIndex] = SharedNativeReaderTextRange(last.start, maxOf(last.end, range.end))
        } else {
            merged += range
        }
    }
    return merged
}

/** Reads the inclusive-start, exclusive-end ranges a renderer's `getPathForRange` expects. */

internal fun UserHighlight.nativeSpanStyle(): SpanStyle = nativeSpanStyle(
    color = renderColor(legacyAlpha = SharedNativeHighlightPaintPlan.LEGACY_HIGHLIGHT_ALPHA),
    style = style
)

/**
 * Paint-only span for a highlight, given its colour and style.
 *
 * Background highlights paint a background, line styles paint a decoration. Line styles must carry
 * the colour explicitly: without it the text-decoration inherits the text colour, so an underline
 * highlight silently loses its colour wherever the two differ.
 *
 * Layout-affecting metrics are never set. `SpanStyle` carries no line height, and leaving font size,
 * letter spacing, baseline shift and transform unspecified is what keeps a highlight from shifting
 * the text around it.
 */
internal fun nativeSpanStyle(color: Color, style: HighlightStyle): SpanStyle = when (style) {
    HighlightStyle.BACKGROUND -> SpanStyle(background = color)
    HighlightStyle.UNDERLINE, HighlightStyle.WAVY_UNDERLINE -> SpanStyle(
        textDecoration = TextDecoration.Underline,
        color = color
    )

    HighlightStyle.STRIKETHROUGH -> SpanStyle(
        textDecoration = TextDecoration.LineThrough,
        color = color
    )
}

internal fun logNativeHighlightMapResult(
    reason: String,
    highlight: UserHighlight,
    chapterIndex: Int?,
    pageIndex: Int?,
    blockIndex: Int?,
    blockCharOffset: Int?,
    blockCfi: String?,
    textStartOffset: Int,
    textLength: Int,
    range: SharedNativeReaderTextRange?,
    text: String?
) {
    val locator = highlight.locator.withFallbacks(
        chapterIndex = highlight.chapterIndex,
        cfi = highlight.cfi,
        textQuote = highlight.text
    )
    logSharedReaderDiagnostic(DesktopHighlightMapLogTag) {
        val renderPage = pageIndex?.let { it + 1 }?.toString() ?: "null"
        val locatorPage = locator.pageIndex?.let { it + 1 }?.toString() ?: "null"
        val textEndOffset = textStartOffset + textLength
        val localRange = range?.let { "${it.start}..${it.end}" } ?: "none"
        val absoluteRange = range
            ?.let { "${textStartOffset + it.start}..${textStartOffset + it.end}" }
            ?: "none"
        val blockText = text
        val matchedText = if (
            range != null &&
            blockText != null &&
            range.start >= 0 &&
            range.end <= blockText.length &&
            range.start < range.end
        ) {
            blockText.substring(range.start, range.end).sharedNativeLogPreview(120)
        } else {
            ""
        }
        "native_highlight_match reason=$reason id=\"${highlight.id.sharedNativeLogPreview(64)}\" " +
            "color=${highlight.color.name} renderChapter=${chapterIndex ?: "null"} renderPage=$renderPage " +
            "block=${blockIndex ?: "null"} blockChar=${blockCharOffset ?: "null"} " +
            "textRange=$textStartOffset..$textEndOffset textLen=$textLength local=$localRange absolute=$absoluteRange " +
            "locatorChapter=${locator.chapterIndex ?: "null"} legacyChapter=${highlight.chapterIndex} " +
            "locatorPage=$locatorPage locatorOffsets=${locator.startOffset ?: "null"}..${locator.endOffset ?: "null"} " +
            "locatorBlock=${locator.blockIndex ?: "null"} locatorChar=${locator.charOffset ?: "null"} " +
            "locatorCfi=\"${locator.cfi.orEmpty().sharedNativeLogPreview(120)}\" " +
            "blockCfi=\"${blockCfi.orEmpty().sharedNativeLogPreview(120)}\" " +
            "quote=\"${(locator.textQuote ?: highlight.text).sharedNativeLogPreview(120)}\" " +
            "matched=\"${matchedText}\" blockText=\"${text.orEmpty().sharedNativeLogPreview(120)}\""
    }
}

internal fun sharedNativeLocatorHighlightRangeInBlock(
    highlight: UserHighlight,
    blockCfi: String?,
    blockIndex: Int?,
    textStartOffset: Int,
    textLength: Int,
    text: String?
): SharedNativeReaderTextRange? {
    if (highlight.hasSharedNativeMultipartCfiRange()) return null
    val locatorBlockIndex = highlight.locator.blockIndex
    val blockMatchesLocator = locatorBlockIndex != null && locatorBlockIndex == blockIndex
    val cfiMatchesBlock = highlight.sharedNativeCfiTouchesBlock(blockCfi)
    val hasStructuralScope = locatorBlockIndex != null || highlight.sharedNativeSourceCfi().startsWith("/")
    if (hasStructuralScope && !blockMatchesLocator && !cfiMatchesBlock) return null
    val start = highlight.locator.startOffset ?: return null
    val end = highlight.locator.endOffset ?: return null
    val rangeStart = minOf(start, end)
    val rangeEnd = maxOf(start, end)
    val textEndOffset = textStartOffset + textLength
    val locatorRange = if (hasStructuralScope) {
        val localStart = sharedNativeScopedOffsetToLocalOrNull(rangeStart, textStartOffset, textLength)
        val localEnd = sharedNativeScopedOffsetToLocalOrNull(rangeEnd, textStartOffset, textLength)
        if (localStart != null && localEnd != null && localStart < localEnd) {
            SharedNativeReaderTextRange(localStart, localEnd)
        } else {
            null
        }
    } else {
        if (rangeEnd <= textStartOffset || rangeStart >= textEndOffset) {
            null
        } else {
            val localStart = (rangeStart - textStartOffset).coerceIn(0, textLength)
            val localEnd = (rangeEnd - textStartOffset).coerceIn(localStart, textLength)
            if (localStart < localEnd) SharedNativeReaderTextRange(localStart, localEnd) else null
        }
    }
    if (locatorRange == null && highlight.sharedNativeSourceCfi().startsWith("/")) return null
    val quoteRange = text
        ?.let { blockText ->
            sharedNativeHighlightTextRangeInBlock(
                blockText = blockText,
                highlightText = highlight.text,
                preferredStart = locatorRange?.start
            )
        }
    if (
        locatorRange != null &&
        quoteRange != null &&
        text != null &&
        !locatorRange.matchesSharedNativeHighlightText(text, highlight.text)
    ) {
        return quoteRange
    }
    return locatorRange ?: quoteRange
}

internal fun sharedNativeScopedOffsetToLocalOrNull(
    offset: Int,
    textStartOffset: Int,
    textLength: Int
): Int? {
    val textEndOffset = textStartOffset + textLength
    return when {
        offset in 0..textLength -> offset
        offset in textStartOffset..textEndOffset -> offset - textStartOffset
        else -> null
    }
}

internal fun sharedNativeBlockLocatorHighlightRangeInBlock(
    highlight: UserHighlight,
    blockIndex: Int?,
    blockCharOffset: Int?,
    textLength: Int,
    text: String?
): SharedNativeReaderTextRange? {
    val locatorBlockIndex = highlight.locator.blockIndex ?: return null
    if (blockIndex == null || locatorBlockIndex != blockIndex) return null
    val locatorCharOffset = highlight.locator.charOffset ?: return null
    val textStartOffset = blockCharOffset ?: 0
    val textEndOffset = textStartOffset + textLength
    val containsOffset = if (textLength == 0) {
        locatorCharOffset == textStartOffset
    } else {
        locatorCharOffset >= textStartOffset && locatorCharOffset < textEndOffset
    }
    if (!containsOffset) return null
    val localStart = (locatorCharOffset - textStartOffset).coerceIn(0, textLength)
    val quoteRange = text
        ?.let { blockText ->
            sharedNativeHighlightTextRangeInBlock(
                blockText = blockText,
                highlightText = highlight.locator.textQuote ?: highlight.text,
                preferredStart = localStart
            )
        }
    if (quoteRange != null) return quoteRange
    val fallbackLength = (highlight.locator.textQuote ?: highlight.text)
        .takeIf { it.isNotBlank() }
        ?.length
        ?: return null
    val localEnd = (localStart + fallbackLength).coerceIn(localStart, textLength)
    return if (localStart < localEnd) SharedNativeReaderTextRange(localStart, localEnd) else null
}

internal fun ReaderLocator.hasSharedNativeStructuralScope(fallbackCfi: String): Boolean {
    val sourceCfi = cfi?.takeIf { it.isNotBlank() } ?: fallbackCfi
    return blockIndex != null || sourceCfi.startsWith("/")
}

internal fun UserHighlight.sharedNativeSourceCfi(): String {
    return locator.cfi?.takeIf { it.isNotBlank() } ?: cfi
}

internal fun UserHighlight.hasSharedNativeMultipartCfiRange(): Boolean {
    val parts = sharedNativeSourceCfi()
        .split('|')
        .mapNotNull { it.sharedNativeCfiPointOrNull() }
    if (parts.size < 2) return false
    val start = parts.first().path
    return parts.drop(1).any { !sharedNativeCfiPathsEquivalent(start, it.path) }
}

internal fun UserHighlight.sharedNativeCfiTouchesBlock(blockCfi: String?): Boolean {
    val blockPath = blockCfi?.takeIf { it.startsWith("/") } ?: return false
    return sharedNativeSourceCfi()
        .split('|')
        .mapNotNull { it.sharedNativeCfiPointOrNull() }
        .any { sharedNativeCfiPathsEquivalent(it.path, blockPath) }
}

internal fun SharedNativeReaderTextRange.matchesSharedNativeHighlightText(
    blockText: String,
    highlightText: String
): Boolean {
    if (start !in 0..end || end > blockText.length || highlightText.isBlank()) return true
    val actual = blockText.substring(start, end).sharedNativeComparableText()
    val expected = highlightText.sharedNativeComparableText()
    if (actual.isBlank() || expected.isBlank()) return true
    return actual == expected || expected.contains(actual) || actual.contains(expected)
}

internal fun sharedNativeHighlightTextRangeInBlock(
    blockText: String,
    highlightText: String,
    preferredStart: Int? = null
): SharedNativeReaderTextRange? {
    val quote = highlightText.trim().takeIf { it.isNotBlank() } ?: return null
    if (blockText.isEmpty()) return null
    if (quote.contains(blockText, ignoreCase = false) || quote.contains(blockText, ignoreCase = true)) {
        return SharedNativeReaderTextRange(0, blockText.length)
    }
    val exact = blockText.nearestIndexOf(quote, preferredStart, ignoreCase = false)
    if (exact >= 0) {
        return SharedNativeReaderTextRange(exact, (exact + quote.length).coerceAtMost(blockText.length))
    }
    val relaxed = blockText.nearestIndexOf(quote, preferredStart, ignoreCase = true)
    if (relaxed >= 0) {
        return SharedNativeReaderTextRange(relaxed, (relaxed + quote.length).coerceAtMost(blockText.length))
    }
    return sharedNativeFuzzyTextRange(blockText, quote)
}

internal fun String.nearestIndexOf(
    needle: String,
    preferredStart: Int?,
    ignoreCase: Boolean
): Int {
    if (needle.isEmpty()) return -1
    if (preferredStart == null) return indexOf(needle, ignoreCase = ignoreCase)
    var best = -1
    var bestDistance = Int.MAX_VALUE
    var searchStart = 0
    while (searchStart <= length) {
        val index = indexOf(needle, startIndex = searchStart, ignoreCase = ignoreCase)
        if (index < 0) break
        val distance = kotlin.math.abs(index - preferredStart)
        if (distance < bestDistance) {
            best = index
            bestDistance = distance
        }
        searchStart = index + 1
    }
    return best
}

internal fun sharedNativeFuzzyTextRange(
    source: String,
    target: String,
    ignoreCase: Boolean = true
): SharedNativeReaderTextRange? {
    if (target.isBlank()) return null
    val targetWords = target.split("\\s+".toRegex()).filter { it.isNotEmpty() }
    if (targetWords.isEmpty()) return null
    var searchStart = 0
    while (searchStart < source.length) {
        val firstIndex = source.indexOf(targetWords[0], searchStart, ignoreCase = ignoreCase)
        if (firstIndex < 0) return null
        var currentIndex = firstIndex + targetWords[0].length
        var allMatch = true
        for (index in 1 until targetWords.size) {
            while (currentIndex < source.length && source[currentIndex].isWhitespace()) {
                currentIndex++
            }
            if (currentIndex >= source.length) {
                allMatch = false
                break
            }
            val word = targetWords[index]
            if (source.regionMatches(currentIndex, word, 0, word.length, ignoreCase = ignoreCase)) {
                currentIndex += word.length
            } else {
                allMatch = false
                break
            }
        }
        if (allMatch) return SharedNativeReaderTextRange(firstIndex, currentIndex)
        searchStart = firstIndex + 1
    }
    return null
}

internal fun String.sharedNativeComparableText(): String {
    return replace(Regex("\\s+"), " ").trim()
}

internal fun sharedNativeHighlightRangeForBlock(
    highlight: UserHighlight,
    blockCfi: String?,
    textStartOffset: Int,
    textLength: Int,
    text: String?,
    blockIndex: Int? = null,
    blockCharOffset: Int? = null,
    chapterTextIndex: EpubChapterTextIndex? = null
): SharedNativeReaderTextRange? {
    // With a chapter index the resolver decides, and the legacy chain below never runs. The chain's
    // second step intersects a locator's offsets with the block's, and block offsets are
    // element-relative (§4), so that intersection compares two coordinate spaces; the third step
    // matches text per block, which paints a repeated sentence on every block holding a copy. Both
    // are kept only as a fallback for surfaces with no index, such as desktop.
    if (chapterTextIndex != null) {
        val range = chapterTextIndex.rangeInBlockFragment(
            highlight = highlight,
            blockIndex = blockIndex,
            blockCfi = blockCfi,
            // On the indexed path textStartOffset is the fragment's startCharOffsetInSource, the
            // coordinate the resolver's segments are mapped into.
            fragmentSourceStart = textStartOffset,
            fragmentTextLength = textLength
        ) ?: return null
        return SharedNativeReaderTextRange(range.first, range.last + 1)
    }
    sharedNativeBlockLocatorHighlightRangeInBlock(
        highlight = highlight,
        blockIndex = blockIndex,
        blockCharOffset = blockCharOffset,
        textLength = textLength,
        text = text
    )?.let { return it }
    sharedNativeLocatorHighlightRangeInBlock(
        highlight = highlight,
        blockCfi = blockCfi,
        blockIndex = blockIndex,
        textStartOffset = textStartOffset,
        textLength = textLength,
        text = text
    )?.let { return it }
    sharedNativeHighlightRangeInBlock(
        highlight = highlight,
        blockCfi = blockCfi,
        textStartOffset = textStartOffset,
        textLength = textLength,
        text = text
    )?.let { return it }
    if (highlight.locator.hasTextRange) return null
    return null
}

internal fun sharedNativeVisibleHighlightsForPage(
    highlights: List<UserHighlight>,
    page: ReaderPage
): List<UserHighlight> {
    return highlights.visibleInPage(page)
}

/**
 * The tag's annotations covering an offset, in the order they were added.
 *
 * All of them, not the first. A reader may highlight the same words twice, and those annotations
 * overlap; taking the first made whichever highlight was added second unreachable by tap, so one of
 * the two could not be opened, recoloured or deleted.
 */
internal fun AnnotatedString.stringAnnotationsAt(tag: String, offset: Int): List<String> {
    if (isEmpty()) return emptyList()
    val start = offset.coerceIn(0, (length - 1).coerceAtLeast(0))
    val end = (start + 1).coerceAtMost(length)
    return getStringAnnotations(tag, start, end).map { it.item }
}

/** The last of [stringAnnotationsAt]: the annotation drawn on top, and so the one a tap means. */
internal fun AnnotatedString.stringAnnotationAt(tag: String, offset: Int): String? =
    stringAnnotationsAt(tag, offset).lastOrNull()

/** A half-open character range: [start] inclusive, [end] exclusive. */
internal data class SharedNativeReaderTextRange(
    val start: Int,
    val end: Int
)

internal fun sharedNativeHighlightRangeInBlock(
    highlight: UserHighlight,
    blockCfi: String?,
    textStartOffset: Int,
    textLength: Int,
    text: String?
): SharedNativeReaderTextRange? {
    val cfi = highlight.sharedNativeSourceCfi().takeIf { it.contains('|') || it.startsWith("/") } ?: return null
    val blockPath = blockCfi?.takeIf { it.startsWith("/") } ?: return null
    val parts = cfi.split('|')
    val start = parts.firstOrNull()?.sharedNativeCfiPointOrNull() ?: return null
    val end = parts.lastOrNull()?.sharedNativeCfiPointOrNull() ?: start
    val startMatches = sharedNativeCfiPathsEquivalent(start.path, blockPath)
    val endMatches = sharedNativeCfiPathsEquivalent(end.path, blockPath)
    val isIntermediate = !startMatches && !endMatches &&
        parts.size > 1 &&
        readerCfiPathStrictlyBetween(blockPath, start.path, end.path)
    if (!startMatches && !endMatches && !isIntermediate) return null

    // Clamping an offset from another block onto this block's tail paints a ghost highlight.
    var localStart = if (startMatches) {
        sharedNativeScopedOffsetToLocalOrNull(start.offset, textStartOffset, textLength) ?: return null
    } else {
        0
    }
    var localEnd = if (endMatches) {
        sharedNativeScopedOffsetToLocalOrNull(end.offset, textStartOffset, textLength) ?: return null
    } else {
        textLength
    }
    if (startMatches && endMatches && localEnd < localStart) {
        localStart = localEnd.also { localEnd = localStart }
    }
    localStart = localStart.coerceIn(0, textLength)
    localEnd = localEnd.coerceIn(localStart, textLength)
    val cfiRange = if (localStart < localEnd) {
        SharedNativeReaderTextRange(localStart, localEnd)
    } else {
        null
    }
    val quoteRange = text
        ?.let { blockText ->
            sharedNativeHighlightTextRangeInBlock(
                blockText = blockText,
                highlightText = highlight.text,
                preferredStart = cfiRange?.start ?: localStart
            )
        }
    if (
        cfiRange != null &&
        quoteRange != null &&
        text != null &&
        !cfiRange.matchesSharedNativeHighlightText(text, highlight.text)
    ) {
        return quoteRange
    }
    return cfiRange ?: quoteRange
}

/**
 * Split a `path:offset` CFI point. Delegates to the shared CFI arithmetic, which is Android's
 * `CfiUtils` body moved verbatim — see `ReaderCfiPaths.kt` for why a malformed offset suffix
 * resolves to 0 rather than rejecting the point.
 */
internal fun String.sharedNativeCfiPointOrNull(): ReaderCfiPoint? = readerCfiPointOrNull(this)

internal fun sharedNativeCfiPathsEquivalent(first: String, second: String): Boolean {
    if (first == second || first.startsWith("$second/") || second.startsWith("$first/")) return true
    val firstParts = first.split('/').filter { it.isNotEmpty() }
    val secondParts = second.split('/').filter { it.isNotEmpty() }
    if (firstParts == secondParts) return true
    return firstParts.size == secondParts.size &&
        firstParts.isNotEmpty() &&
        firstParts.drop(1) == secondParts.drop(1)
}

internal const val ReaderNativeAnnotationHighlight = "HIGHLIGHT"
internal const val DesktopHighlightMapLogTag = "EpistemeDesktopHighlightMap"

private fun String.sharedNativeLogPreview(maxLength: Int = 96): String {
    return replace(Regex("\\s+"), " ")
        .trim()
        .let { if (it.length <= maxLength) it else it.take(maxLength) + "..." }
        .replace("\"", "\\\"")
}
