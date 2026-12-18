package io.github.fpqc.doxa.desktop

import io.github.fpqc.doxa.shared.PdfDisplayMode
import io.github.fpqc.doxa.shared.pdf.PdfSpreadLayout
import io.github.fpqc.doxa.shared.reader.ReaderSettings
import kotlin.math.roundToInt

internal fun desktopPdfPageScrubTarget(
    value: Float,
    pageCount: Int,
    displayMode: PdfDisplayMode,
    settings: ReaderSettings
): Int {
    val clampedPage = value.roundToInt().coerceIn(0, (pageCount - 1).coerceAtLeast(0))
    return if (displayMode == PdfDisplayMode.PAGINATION) {
        PdfSpreadLayout.normalizePageIndex(clampedPage, pageCount, settings)
    } else {
        clampedPage
    }
}

internal fun desktopPdfPageScrubCommitTarget(
    previewPage: Int?,
    currentPage: Int,
    pageCount: Int
): Int {
    return (previewPage ?: currentPage).coerceIn(0, (pageCount - 1).coerceAtLeast(0))
}
