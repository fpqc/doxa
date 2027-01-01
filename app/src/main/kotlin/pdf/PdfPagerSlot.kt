package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.shared.pdf.PdfSpreadLayout
import io.github.fpqc.doxa.shared.reader.ReaderSettings

/** [count] includes inserted blank pages. Empty documents map to the placeholder slot. */
internal fun pdfPagerSlot(displayPage: Int, count: Int, settings: ReaderSettings): Int {
    val start = PdfSpreadLayout.normalizePageIndex(displayPage, count, settings)
    if (!PdfSpreadLayout.isTwoPageSpreadEnabled(settings)) return start
    // Starts are 0, 2, 4, ... or 0, 1, 3, ... with a standalone cover.
    // Rounding the normalized start up to the next pair maps both to 0, 1, 2, ...
    return (start + 1) / 2
}
