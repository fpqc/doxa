package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.shared.pdf.SHARED_PDF_REFLOW_FORMAT_VERSION
import io.github.fpqc.doxa.shared.pdf.SHARED_PDF_REFLOW_VERSION_META_NAME
import io.github.fpqc.doxa.shared.pdf.SharedPdfReflowCharBox
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android JNI stores PDFium boxes as [left, bottom, right, top] with Y increasing upwards.
 * Normalize either vertical ordering before grouping glyphs by the highest ink on the line.
 */
class PdfToHtmlGeneratorReflowLineKeysTest {
    @Test
    fun `pdfium wrap cue stays on the previous glyph without shifting indices`() {
        val raw = "ob\uFFFEjective\uFFFE"
        val chars = raw.indices.map { PdfToHtmlGenerator.reflowCharText(raw, it) }
        assertEquals("b\u00AD", chars[1])
        assertEquals("", chars[2])
        assertEquals("j", chars[3])
        assertEquals("ob\u00ADjective", chars.joinToString(""))
    }

    @Test
    fun `the lower vertical is the box bottom`() {
        val boxes = floatArrayOf(
            10f, 700f, 120f, 712f, // left, bottom, right, top
            10f, 688f, 120f, 700f
        )

        assertEquals(700f, SharedPdfReflowCharBox(boxes, 0).bottom, 0f)
        assertEquals(688f, SharedPdfReflowCharBox(boxes, 1).bottom, 0f)
        assertEquals(10f, SharedPdfReflowCharBox(boxes, 0).left, 0f)
        assertEquals(120f, SharedPdfReflowCharBox(boxes, 0).right, 0f)
        assertTrue(SharedPdfReflowCharBox(boxes, 0).isValid)
    }

    @Test
    fun `a box that stored its top second yields the same bottom`() {
        val topSecond = floatArrayOf(10f, 712f, 120f, 700f)

        assertEquals(700f, SharedPdfReflowCharBox(topSecond, 0).bottom, 0f)
    }

    @Test
    fun `missing or degenerate boxes yield no position`() {
        assertTrue(SharedPdfReflowCharBox(null, 0).bottom.isNaN())
        val short = floatArrayOf(1f, 2f, 3f)
        assertTrue(SharedPdfReflowCharBox(short, 0).bottom.isNaN())
        // A zero-width box has no live area: it must not anchor a line.
        val empty = floatArrayOf(5f, 10f, 5f, 20f)
        assertFalse(SharedPdfReflowCharBox(empty, 0).isValid)
    }

    @Test
    fun `a generated file written by an older generator is stale`() {
        val dir = File(System.getProperty("java.io.tmpdir"), "reflow-stale-${System.nanoTime()}")
        dir.mkdirs()
        try {
            val missing = File(dir, "missing.html")
            assertTrue(PdfToHtmlGenerator.isStale(missing))

            val unstamped = File(dir, "unstamped.html").apply { writeText("<html><head><title>x</title></head></html>") }
            assertTrue(PdfToHtmlGenerator.isStale(unstamped))

            val current = File(dir, "current.html").apply {
                writeText(
                    "<html>\n<head>\n<meta name=\"$SHARED_PDF_REFLOW_VERSION_META_NAME\" " +
                        "content=\"$SHARED_PDF_REFLOW_FORMAT_VERSION\">\n</head></html>"
                )
            }
            assertFalse(PdfToHtmlGenerator.isStale(current))

            val older = File(dir, "older.html").apply {
                writeText(
                    "<html>\n<head>\n<meta name=\"$SHARED_PDF_REFLOW_VERSION_META_NAME\" " +
                        "content=\"${SHARED_PDF_REFLOW_FORMAT_VERSION - 1}\">\n</head></html>"
                )
            }
            assertTrue(PdfToHtmlGenerator.isStale(older))
        } finally {
            dir.deleteRecursively()
        }
    }
}
