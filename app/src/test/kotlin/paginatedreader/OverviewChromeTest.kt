package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverviewChromeTest {
    @Test fun tallPhoneCentersTheWholePaperIncludingTheStatusStrip() {
        val viewport = 946.dp
        val immersive = OverviewChrome(55.dp, 100.dp, 24.dp) { null }
        val normal = OverviewChrome(55.dp, 100.dp, 24.dp, paperInset = 44.dp) { null }
        val before = previewFrame(448.dp, viewport, immersive)
        val after = previewFrame(448.dp, viewport, normal)
        assertEquals(.70f, after.scale, .001f)
        assertEquals(15.4f, (before.top - after.top).value, .01f)
        val bottom = after.top + (viewport + normal.paperInset) * after.scale
        assertEquals(24f, (after.captionCenter - bottom).value, .01f)
        assertTrue(after.captionCenter + 16.dp <= viewport - normal.toolsBelow)
    }

    @Test fun shortWindowsFitTheStripAndTheLastLineBeforeTheCaption() {
        for ((w, h) in listOf(320 to 568, 840 to 412)) {
            val chrome = OverviewChrome(103.dp, 132.dp, 44.dp, paperInset = 36.dp) { null }
            val frame = previewFrame(w.dp, h.dp, chrome)
            val bottom = frame.top + (h.dp + chrome.paperInset) * frame.scale
            assertTrue(frame.top >= chrome.toolsAbove)
            assertTrue(frame.captionCenter >= bottom + 23.dp)
            assertTrue(frame.captionCenter + 16.dp <= h.dp - chrome.toolsBelow)
        }
    }

    @Test fun wideSearchKeepsNormalPaperSizeAndSliderClearance() {
        val chrome = OverviewChrome(55.dp, 132.dp, 44.dp) { null }
        val frame = previewFrame(998.dp, 412.dp, chrome)
        assertEquals(.40f, frame.scale, .001f)
        assertTrue(frame.captionCenter >= frame.top + 412.dp * frame.scale + 23.dp)
        assertTrue(frame.captionCenter + 16.dp <= 412.dp - chrome.toolsBelow)
    }

    @Test fun keepPaperAndCaptionBetweenTheBars() {
        for ((w, h) in listOf(448 to 946, 998 to 412, 320 to 568, 712 to 320)) {
            for (toolbar in listOf(0, 45)) for (caption in listOf(24, 44)) {
                val chrome = OverviewChrome(103.dp, (132 + toolbar).dp, caption.dp) { null }
                val frame = previewFrame(w.dp, h.dp, chrome)
                val paperBottom = frame.top + h.dp * frame.scale
                assertTrue(frame.top >= chrome.toolsAbove)
                if (h == 320) {
                    assertEquals(0.dp, frame.captionCenter)
                    assertTrue(paperBottom <= h.dp - chrome.toolsBelow)
                    continue
                }
                assertTrue(frame.captionCenter >= paperBottom + 23.dp)
                assertTrue(frame.captionCenter + 16.dp <= h.dp - chrome.toolsBelow)
                if (h >= 568) assertEquals(caption.toFloat(), (frame.captionCenter - paperBottom).value, .01f)
            }
        }
    }
}
