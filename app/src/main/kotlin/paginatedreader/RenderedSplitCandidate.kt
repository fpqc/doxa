package io.github.fpqc.doxa.paginatedreader

import kotlin.math.roundToInt

private val splitWordSeparator = Regex("\\s+")

internal class RenderedSplitCandidate(
    val splitOffset: Int,
    val prefixHeightPx: Int,
    val prefixLineCount: Int,
    val remainingLineCount: Int,
    private val lastLineText: String,
    visibleEdges: Iterator<Float>,
    private val contentWidthPx: Int
) {
    // Candidates belong to one sequential search. A single fitting break never
    // needs ranking, so leave its remaining glyphs and word count untouched.
    val lastLineVisualGapPx by lazy(LazyThreadSafetyMode.NONE) {
        (contentWidthPx - visibleEdges.asSequence().maxOrNull()!!).roundToInt()
    }
    val lastLineChars get() = lastLineText.length
    val lastLineWords by lazy(LazyThreadSafetyMode.NONE) {
        lastLineText.split(splitWordSeparator).count { it.isNotBlank() }
    }
    val sparseLastLine: Boolean
        get() = lastLineVisualGapPx >= contentWidthPx * 0.20f ||
            (lastLineVisualGapPx >= contentWidthPx * 0.08f && lastLineWords <= 4)
}

internal fun isBetterRenderedJustifySplitCandidate(
    candidate: RenderedSplitCandidate,
    current: RenderedSplitCandidate
): Boolean {
    if (candidate.sparseLastLine != current.sparseLastLine) {
        return !candidate.sparseLastLine
    }
    if (candidate.sparseLastLine) {
        if (candidate.lastLineVisualGapPx != current.lastLineVisualGapPx) {
            return candidate.lastLineVisualGapPx < current.lastLineVisualGapPx
        }
        return candidate.splitOffset > current.splitOffset
    }
    if (candidate.prefixLineCount != current.prefixLineCount) {
        return candidate.prefixLineCount > current.prefixLineCount
    }
    if (candidate.lastLineVisualGapPx != current.lastLineVisualGapPx) {
        return candidate.lastLineVisualGapPx < current.lastLineVisualGapPx
    }
    return candidate.splitOffset > current.splitOffset
}
