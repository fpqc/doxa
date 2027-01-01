package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import io.github.fpqc.doxa.pdf.data.VirtualPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfDisplayRatiosTest {
    private val original = listOf(.5f, 2f)
    private val blank = VirtualPage.BlankPage("inserted", 100, 200)
    private val start = PdfPoint(.1f, .2f)
    private val point = PdfPoint(.6f, .26f, 32L)
    private val ink = PdfAnnotation(
        type = AnnotationType.INK, pageIndex = 1, points = listOf(start),
        color = Color.Black, strokeWidth = .01f, id = "test", identity = null,
    )

    private fun project(source: List<Float>, layout: List<VirtualPage>) =
        PdfDisplayRatios({ source }, { layout }).values

    private val snap = PdfDisplayRatios({ original }, { emptyList() })::snap

    @Test fun plainDocumentReusesSourceAndMapsVirtualPagesInDisplayOrder() {
        assertSame(original, project(original, emptyList()))
        val pages = listOf(
            VirtualPage.PdfPage(1), blank, VirtualPage.PdfPage(0),
            VirtualPage.PdfPage(90), blank.copy(height = 0),
        )
        assertEquals(listOf(2f, .5f, .5f, 1f, 1f), project(original, pages))
    }

    @Test fun snapAndHitDistancesKeepTheirAspectAndInputTimestamp() {
        assertSame(point, snap(0, point, null))
        assertSame(point, snap(0, point, start))
        assertEquals(point.copy(y = start.y), snap(1, point, start))
        assertEquals(PdfPoint(.1f, .8f, 21L), snap(0, PdfPoint(.11f, .8f, 21L), start))
        val eraser = PdfPoint(.1f, .23f)
        assertFalse(pdfAnnotationHit(ink, eraser, null, original[0], .02f))
        assertTrue(pdfAnnotationHit(ink, eraser, null, original[1], .02f))
        assertTrue(pdfAnnotationHit(ink, eraser, PdfPoint(.1f, .16f), original[0], .02f))
    }

    @Test fun retainedInkCallbacksFollowBlankInsertionLateRefinementAndNewDocument() {
        val source = mutableStateOf(listOf(.5f, .5f))
        val layout = mutableStateOf<List<VirtualPage>>(emptyList())
        val ratios = PdfDisplayRatios({ source.value }, { layout.value })
        val snapAtSecondPage = { ratios.snap(1, point, start) }
        val erasedOnSecondPage = {
            pdfAnnotationHit(ink, PdfPoint(.1f, .23f), null, ratios[1], .02f)
        }
        assertFalse(erasedOnSecondPage())
        source.value = original
        assertTrue(erasedOnSecondPage())
        assertEquals(point.copy(y = start.y), snapAtSecondPage())

        layout.value = listOf(VirtualPage.PdfPage(0), blank, VirtualPage.PdfPage(1))
        assertEquals(listOf(.5f, .5f, 2f), ratios.values)
        assertFalse(erasedOnSecondPage())
        assertSame(point, snapAtSecondPage())
        assertEquals(point.copy(y = start.y), ratios.snap(2, point, start))
        assertSame(ratios.values, ratios.values)

        layout.value = emptyList()
        source.value = listOf(2f)
        assertEquals(1f, ratios[1])
        assertSame(source.value, ratios.values)
    }
}
