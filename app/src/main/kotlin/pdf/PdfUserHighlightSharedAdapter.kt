package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.shared.pdf.PdfPageBounds
import io.github.fpqc.doxa.shared.pdf.SharedPdfAndroidHighlightColors
import io.github.fpqc.doxa.shared.pdf.SharedPdfAnnotation
import io.github.fpqc.doxa.shared.pdf.sharedPdfHighlightAnnotation

internal fun PdfUserHighlight.toSharedPdfHighlightAnnotation(
    normalizedBounds: List<PdfPageBounds> = emptyList(),
    resolvedColorArgb: Int = colorArgb ?: SharedPdfAndroidHighlightColors.argbForName(color.name),
): SharedPdfAnnotation = sharedPdfHighlightAnnotation(
    id = id,
    pageIndex = pageIndex,
    bounds = normalizedBounds,
    text = text,
    note = note,
    comments = comments,
    colorArgb = resolvedColorArgb,
    highlightStyle = style,
    rangeStart = range.first,
    rangeEndExclusive = range.second,
)
