package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.paginatedreader.data.CapturedPosition
import io.github.fpqc.doxa.paginatedreader.data.LayoutSources
import io.github.fpqc.doxa.pdf.data.VirtualPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// SharedPdfReflowHtml emits one marker paragraph per physical page, even for
// image-only pages. Match whole logical lines so existing converted files work.
private val marker = Regex("""(?m)^[ \t]*— Page ([1-9][0-9]*) —[ \t]*$""")

internal fun pdfPageMarkers(text: String): Sequence<Pair<Int, Int>> =
    marker.findAll(text).mapNotNull { match ->
        match.groupValues[1].toIntOrNull()?.let { (it - 1) to match.range.first }
    }

internal suspend fun textViewPoint(layout: LayoutSources?, page: Int): SourcePoint? =
    withContext(Dispatchers.Default) {
        val text = layout?.source(0)?.logical?.text ?: return@withContext null
        pdfPageMarkers(text).firstOrNull { it.first == page }?.let { SourcePoint(0, it.second) }
    }

internal suspend fun originalPdfPage(captured: CapturedPosition?): Int? = withContext(Dispatchers.Default) {
    val point = captured?.point() ?: return@withContext null
    val text = captured.layout.source(point.sourceIndex)?.logical?.text ?: return@withContext null
    pdfPageMarkers(text).takeWhile { it.second <= point.offset }.lastOrNull()?.first
}

// Blank sheets inserted by the reader have no HTML section. Prefer the next
// physical page, or the last preceding page for trailing blanks.
internal fun textPageForDisplay(layout: List<VirtualPage>, display: Int): Int {
    if (layout.isEmpty()) return display
    val index = display.coerceIn(layout.indices)
    for (i in index..layout.lastIndex) (layout[i] as? VirtualPage.PdfPage)?.let { return it.pdfIndex }
    for (i in index - 1 downTo 0) (layout[i] as? VirtualPage.PdfPage)?.let { return it.pdfIndex }
    return 0
}

internal fun displayPageForText(layout: List<VirtualPage>?, page: Int?, saved: Int?): Int {
    if (page == null) return saved ?: 0
    if (layout.isNullOrEmpty()) return page
    return layout.indexOfFirst { it is VirtualPage.PdfPage && it.pdfIndex == page }
        .takeIf { it >= 0 } ?: saved ?: 0
}
