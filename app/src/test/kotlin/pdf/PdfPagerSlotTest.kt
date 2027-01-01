package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.shared.pdf.PdfSpreadLayout
import io.github.fpqc.doxa.shared.reader.ReaderPageSpreadMode
import io.github.fpqc.doxa.shared.reader.ReaderSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfPagerSlotTest {
    @Test
    fun everyDisplayPageFindsItsSlotIncludingPartialSpreadsAndOutOfBoundsRequests() {
        for (mode in ReaderPageSpreadMode.entries) {
            for (cover in listOf(false, true)) {
                val settings = ReaderSettings(pageSpreadMode = mode, pdfFirstPageStandaloneInSpread = cover)
                for (count in (-2..128) + listOf(9_999, 10_000)) {
                    val starts = PdfSpreadLayout.spreadStartPageIndices(count, settings)
                    val last = starts.lastIndex.coerceAtLeast(0)
                    assertEquals(0, pdfPagerSlot(Int.MIN_VALUE, count, settings))
                    assertEquals(0, pdfPagerSlot(-1, count, settings))
                    assertEquals(last, pdfPagerSlot(count, count, settings))
                    assertEquals(last, pdfPagerSlot(Int.MAX_VALUE, count, settings))
                    starts.forEachIndexed { slot, start ->
                        val end = starts.getOrNull(slot + 1) ?: count
                        for (page in start until end) {
                            assertEquals(slot, pdfPagerSlot(page, count, settings))
                        }
                    }
                }
            }
        }
    }

    @Test
    fun normalizationPreventsOverflowForTheLargestPageRequest() {
        val settings = ReaderSettings(pageSpreadMode = ReaderPageSpreadMode.TWO_PAGE)
        assertEquals(Int.MAX_VALUE / 2, pdfPagerSlot(Int.MAX_VALUE, Int.MAX_VALUE, settings))
    }
}
