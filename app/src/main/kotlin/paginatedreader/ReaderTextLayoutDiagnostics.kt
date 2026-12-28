package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.TextLayoutResult
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun logAndroidEpubTextWrapIfNeeded(
    pageIndex: Int,
    block: TextContentBlock,
    layout: TextLayoutResult,
    coordinates: LayoutCoordinates,
    pageContentBounds: AndroidEpubPageContentBounds?,
    diagnosticsContext: String,
    previousSignature: String?
): String? {
    val bounds = pageContentBounds ?: return previousSignature
    val boxWidthPx = coordinates.size.width
    if (boxWidthPx <= 0 || layout.lineCount <= 0) return previousSignature

    var maxLineVisualWidthPx = 0
    var maxLineRightPx = 0
    var minLineLeftPx = Int.MAX_VALUE
    var shortNonBlankLineCount = 0
    var nonBlankLineCount = 0
    val lineSamples = mutableListOf<String>()
    val sampleLimit = minOf(layout.lineCount, 8)
    for (line in 0 until layout.lineCount) {
        val lineStart = layout.getLineStart(line)
        val lineEnd = layout.getLineEnd(line, visibleEnd = true)
        val lineEndSafe = lineEnd.coerceIn(lineStart, layout.layoutInput.text.length)
        val lineText = layout.layoutInput.text.text.substring(lineStart, lineEndSafe)
        val lineLeft = layout.getLineLeft(line)
        val lineRight = layout.getLineRight(line)
        val lineVisualWidth = abs(lineRight - lineLeft).roundToInt()
        maxLineVisualWidthPx = maxOf(maxLineVisualWidthPx, lineVisualWidth)
        maxLineRightPx = maxOf(maxLineRightPx, maxOf(lineLeft, lineRight).roundToInt())
        minLineLeftPx = minOf(minLineLeftPx, minOf(lineLeft, lineRight).roundToInt())
        if (lineText.isNotBlank()) {
            nonBlankLineCount++
            if (lineVisualWidth < boxWidthPx * AndroidEpubWrapShortLineFraction && lineText.length >= 2) {
                shortNonBlankLineCount++
            }
        }
        if (line < sampleLimit) {
            lineSamples += "${line}:${lineStart}..$lineEnd:${lineVisualWidth}px:'${lineText.replace('\n', ' ').take(24)}'"
        }
    }

    val leftOverflowPx = (-minLineLeftPx).coerceAtLeast(0)
    val rightOverflowPx = (maxLineRightPx - boxWidthPx).coerceAtLeast(0)
    val lineOverflowPx = readerHorizontalOverflowPx(
        minLineLeftPx = minLineLeftPx,
        maxLineRightPx = maxLineRightPx,
        maxLineVisualWidthPx = maxLineVisualWidthPx,
        boxWidthPx = boxWidthPx
    )
    val narrowBox = boxWidthPx < (bounds.widthPx * AndroidEpubWrapNarrowWidthFraction).roundToInt()
    val manyShortLines = nonBlankLineCount >= 3 && shortNonBlankLineCount >= maxOf(2, nonBlankLineCount / 3)
    val textChars = block.content.text.length
    if (lineOverflowPx <= AndroidEpubCutoffTolerancePx && !narrowBox && !manyShortLines) {
        return previousSignature
    }

    val signature = "text_wrap:$pageIndex:${block.blockIndex}:$boxWidthPx:${layout.size.width}:${layout.lineCount}:$lineOverflowPx:$shortNonBlankLineCount"
    if (signature == previousSignature) return previousSignature

    val boxLeftRelativePx = coordinates.positionInWindow().x.roundToInt() - (bounds.pageWidthPx - bounds.widthPx) / 2
    logReaderUiAndroidEpubCutoff(
        "cutoff_probe layer=android_text_wrap page=${pageIndex + 1} block=${block.blockIndex} " +
            "kind=${block.androidEpubKindName()} boxWidthPx=$boxWidthPx layoutWidthPx=${layout.size.width} " +
            "pageContentWidthPx=${bounds.widthPx} lineCount=${layout.lineCount} textChars=$textChars " +
            "maxLineVisualWidthPx=$maxLineVisualWidthPx minLineLeftPx=$minLineLeftPx maxLineRightPx=$maxLineRightPx " +
            "leftOverflowPx=$leftOverflowPx rightOverflowPx=$rightOverflowPx lineOverflowPx=$lineOverflowPx " +
            "narrowBox=$narrowBox shortLines=$shortNonBlankLineCount/$nonBlankLineCount " +
            "boxLeftApproxPx=$boxLeftRelativePx textAlign=${layout.layoutInput.style.textAlign} " +
            "fontSize=${layout.layoutInput.style.fontSize} lineHeight=${layout.layoutInput.style.lineHeight} " +
            "sourceRange=${block.androidEpubSourceRangeLabel()} lines=${lineSamples.joinToString("|")} $diagnosticsContext"
    )
    logAndroidEpubEdgeDiag(
        "edge_probe page=${pageIndex + 1} block=${block.blockIndex} kind=${block.androidEpubKindName()} " +
            "boxWidthPx=$boxWidthPx layoutWidthPx=${layout.size.width} contentWidthPx=${bounds.widthPx} " +
            "minLineLeftPx=$minLineLeftPx maxLineRightPx=$maxLineRightPx maxLineVisualWidthPx=$maxLineVisualWidthPx " +
            "leftOverflowPx=$leftOverflowPx rightOverflowPx=$rightOverflowPx lineOverflowPx=$lineOverflowPx " +
            "lineBreak=${layout.layoutInput.style.lineBreak} textAlign=${layout.layoutInput.style.textAlign} " +
            "fontSize=${layout.layoutInput.style.fontSize} lineHeight=${layout.layoutInput.style.lineHeight} " +
            "sourceRange=${block.androidEpubSourceRangeLabel()} textChars=$textChars $diagnosticsContext"
    )
    return signature
}
internal fun logAndroidEpubTextCutoffIfNeeded(
    pageIndex: Int,
    block: TextContentBlock,
    layout: TextLayoutResult,
    coordinates: LayoutCoordinates,
    pageContentBounds: AndroidEpubPageContentBounds?,
    diagnosticsContext: String,
    previousSignature: String?
): String? {
    val boxTopPx = coordinates.positionInWindow().y.roundToInt()
    val boxHeightPx = coordinates.size.height
    val lastLine = layout.lineCount - 1
    val lastLineTopPx = if (lastLine >= 0) layout.getLineTop(lastLine).roundToInt() else 0
    val lastLineBottomPx = if (lastLine >= 0) layout.getLineBottom(lastLine).roundToInt() else layout.size.height
    val lastLineStart = if (lastLine >= 0) layout.getLineStart(lastLine) else 0
    val lastLineEnd = if (lastLine >= 0) layout.getLineEnd(lastLine, visibleEnd = true) else 0
    val overflowBottomInBoxPx = maxOf(layout.size.height, lastLineBottomPx)
    val boxClipPx = overflowBottomInBoxPx - boxHeightPx
    val bounds = pageContentBounds
    val lineBottomInPagePx = if (bounds != null) {
        boxTopPx + overflowBottomInBoxPx - bounds.topPx
    } else {
        overflowBottomInBoxPx
    }
    val contentOverflowPx = bounds?.let { boxTopPx + overflowBottomInBoxPx - it.bottomPx } ?: 0
    val pageClipOverflowPx = bounds?.let { boxTopPx + overflowBottomInBoxPx - it.pageClipBottomPx } ?: 0
    val contentBottomInsetPx = bounds?.let { it.bottomPx - (boxTopPx + overflowBottomInBoxPx) }
    val pageClipBottomInsetPx = bounds?.let { it.pageClipBottomPx - (boxTopPx + overflowBottomInBoxPx) }
    val bottomEdgeRisk = pageClipBottomInsetPx != null && pageClipBottomInsetPx in 0..AndroidEpubCutoffEdgeProbePx
    if (
        boxClipPx <= AndroidEpubCutoffTolerancePx &&
        pageClipOverflowPx <= AndroidEpubCutoffTolerancePx &&
        !bottomEdgeRisk
    ) {
        return previousSignature
    }

    val signature = buildString {
        append(pageIndex)
        append(':')
        append(block.blockIndex)
        append(':')
        append(coordinates.size.width)
        append('x')
        append(boxHeightPx)
        append(':')
        append(layout.size.width)
        append('x')
        append(layout.size.height)
        append(':')
        append(lastLineBottomPx)
        append(':')
        append(bounds?.pageClipBottomPx ?: -1)
    }
    if (signature == previousSignature) return previousSignature

    val layer = if (boxClipPx > AndroidEpubCutoffTolerancePx) {
        "android_text_clip"
    } else if (pageClipOverflowPx > AndroidEpubCutoffTolerancePx) {
        "android_text_page_overflow"
    } else if (bottomEdgeRisk) {
        "android_text_bottom_edge"
    } else {
        "android_text_page_overflow"
    }
    logReaderUiAndroidEpubCutoff(
        "cutoff_probe layer=$layer page=${pageIndex + 1} block=${block.blockIndex} " +
            "kind=${block.androidEpubKindName()} boxPx=${coordinates.size.width}x$boxHeightPx " +
            "layoutPx=${layout.size.width}x${layout.size.height} lines=${layout.lineCount} " +
            "lastLine=$lastLine lastLineTopPx=$lastLineTopPx lastLineBottomPx=$lastLineBottomPx " +
            "lastLineBottomInPagePx=$lineBottomInPagePx boxClipPx=$boxClipPx " +
            "contentOverflowPx=$contentOverflowPx pageClipOverflowPx=$pageClipOverflowPx " +
            "contentBottomInsetPx=${contentBottomInsetPx ?: "unknown"} " +
            "pageClipBottomInsetPx=${pageClipBottomInsetPx ?: "unknown"} " +
            "contentPx=${bounds?.let { "${it.widthPx}x${it.heightPx}" } ?: "unknown"} " +
            "pagePx=${bounds?.let { "${it.pageWidthPx}x${it.pageHeightPx}" } ?: "unknown"} " +
            "lineOffsets=$lastLineStart..$lastLineEnd sourceRange=${block.androidEpubSourceRangeLabel()} " +
            "textChars=${block.content.text.length} expectedHeightPx=${block.expectedHeight} $diagnosticsContext"
    )
    return signature
}
