package io.github.fpqc.doxa.pdf

/** The render list includes prefetch and sometimes a dragged page outside the viewport. */
internal fun pdfViewportPages(pages: List<PdfPageLayout>, top: Float, bottom: Float): IntRange {
    fun overlaps(page: PdfPageLayout) = page.y < bottom && page.y + page.height > top
    val first = pages.firstOrNull(::overlaps) ?: return IntRange.EMPTY
    return first.index..pages.last(::overlaps).index
}
