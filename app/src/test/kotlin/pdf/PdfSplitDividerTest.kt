package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.shared.PdfSplitLayoutPlan
import io.github.fpqc.doxa.shared.PdfSplitOrientation
import io.github.fpqc.doxa.shared.PdfSplitPresentation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfSplitDividerTest {
    private fun divider(rtl: Boolean, orientation: PdfSplitOrientation = PdfSplitOrientation.VERTICAL) =
        PdfSplitDivider(PdfSplitLayoutPlan(PdfSplitPresentation.SPLIT, orientation, 400, 600, 400, .4f), 20, rtl, 7L)

    @Test fun physicalDragMirrorsOnlyTheVerticalDividerInRtl() {
        for (rtl in listOf(false, true)) {
            for (direction in listOf(PdfSplitOrientation.VERTICAL, PdfSplitOrientation.HORIZONTAL)) {
                val divider = divider(rtl, direction)
                divider.preview(10f)
                assertEquals(.4f, divider.drag.displayedFraction, .001f)
                divider.preview(60f)
                val expected = if (rtl && direction == PdfSplitOrientation.VERTICAL) .35f else .45f
                assertEquals(expected, divider.drag.displayedFraction, .001f)
                divider.cancel()
                assertEquals(.4f, divider.drag.displayedFraction, .001f)
            }
        }
    }

    @Test fun submitRejectsInvalidInputAndSendsOnlyCommittedValuesWithWorkspaceRevision() {
        val divider = divider(false)
        divider.preview(60f)
        assertFalse(divider.submit(Float.NaN) { _, _, _ -> error("Unexpected commit") })
        assertNull(divider.drag.previewFraction)
        divider.preview(60f)
        var calls = 0
        assertTrue(divider.submit(divider.drag.displayedFraction) { fraction, orientation, revision ->
            assertEquals(.45f, fraction, .001f)
            assertEquals(PdfSplitOrientation.VERTICAL, orientation)
            assertEquals(7L, revision)
            calls++
        })
        assertEquals(1, calls)
        assertNull(divider.drag.previewFraction)
    }
}
