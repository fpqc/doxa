package io.github.fpqc.doxa.pdf

import android.graphics.Bitmap
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Test

class PdfExportRoundTripTest {
    @Test fun uprightBilingualOverlayAndHighlightSurviveExport() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("blank", ".pdf", context.cacheDir)
        val output = File.createTempFile("export", ".pdf", context.cacheDir)
        try {
            val doc = PdfDocument()
            try {
                val page = doc.startPage(PdfDocument.PageInfo.Builder(400, 600, 1).create())
                page.canvas.drawColor(android.graphics.Color.WHITE)
                doc.finishPage(page)
                source.outputStream().use(doc::writeTo)
            } finally { doc.close() }
            val original = source.readBytes()
            val box = PdfTextBox("box", 0, Rect(.1f, .1f, .9f, .45f),
                "TTTT\nEnglish\nالعربية", Color.Black, Color.Transparent, .045f)
            val mark = PdfUserHighlight(pageIndex = 0, bounds = listOf(RectF(60f, 180f, 220f, 210f)),
                color = PdfHighlightColor.YELLOW, text = "Highlight", range = 0 to 9, note = "Harbor note")
            runBlocking {
                PdfiumAnnotationExporter.exportAnnotatedPdf(context, Uri.fromFile(source), output.outputStream(),
                    null, emptyMap(), textBoxes = listOf(box), highlights = listOf(mark))
            }
            check(original.contentEquals(source.readBytes()))
            if (InstrumentationRegistry.getArguments().getString("keepFixture") == "true") {
                output.copyTo(File(context.cacheDir, "harbor-export.pdf"), overwrite = true)
            }
            PdfRenderer(ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                check(renderer.pageCount == 1)
                renderer.openPage(0).use { page ->
                    val bitmap = Bitmap.createBitmap(400, 600, Bitmap.Config.ARGB_8888)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    // The crossbars of the four Ts belong above their stems.
                    val rows = (60..270).map { y -> (40..360).count { x ->
                        android.graphics.Color.red(bitmap.getPixel(x, y)) < 128
                    } }
                    val top = rows.indexOfFirst { it > 4 }
                    check(top >= 0 && top + 16 < rows.size)
                    check(rows.subList(top, top + 4).max() > 2 * rows[top + 14]) { "Inverted text box" }
                    check(rows.drop(top + 45).any { it > 5 }) { "Missing lower text" }
                    bitmap.recycle()
                }
            }
            // One stale page must not silently drop a note from a successful export.
            val partial = java.io.ByteArrayOutputStream()
            val failure = runCatching {
                runBlocking {
                    PdfiumAnnotationExporter.exportAnnotatedPdf(context, Uri.fromFile(source), partial,
                        null, emptyMap(), highlights = listOf(mark, mark.copy(id = "missing", pageIndex = 1)))
                }
            }.exceptionOrNull()
            check(failure is java.io.IOException && partial.size() == 0)
            check(original.contentEquals(source.readBytes()))
        } finally {
            source.delete()
            output.delete()
        }
    }
}
