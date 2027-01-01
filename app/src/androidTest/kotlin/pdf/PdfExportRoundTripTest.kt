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
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import io.github.fpqc.doxa.pdf.data.VirtualPage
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

    // A 90-degree page with an existing note from another editor. Keep the
    // cross-reference offsets byte-based by using only ASCII in this fixture.
    private fun rotatedPage(cropped: Boolean = false): ByteArray {
        val boxes = if (cropped) {
            "/MediaBox [0 0 800 600] /CropBox [100.25 80.5 700.25 480.5]"
        } else {
            "/MediaBox [0 0 600 400]"
        }
        val objects = listOf(
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Count 1 /Kids [3 0 R] >>",
            "<< /Type /Page /Parent 2 0 R $boxes /Rotate 90 " +
                "/Resources << >> /Contents 4 0 R /Annots [5 0 R] >>",
            "<< /Length 3 >>\nstream\nq Q\nendstream",
            "<< /Type /Annot /Subtype /Text /Rect [510 320 530 340] /Contents (Original note) >>"
        )
        return buildString {
            append("%PDF-1.7\n")
            val offsets = objects.mapIndexed { index, body ->
                val offset = length
                append("${index + 1} 0 obj\n$body\nendobj\n")
                offset
            }
            val table = length
            append("xref\n0 6\n0000000000 65535 f \n")
            offsets.forEach { append(it.toString().padStart(10, '0')).append(" 00000 n \n") }
            append("trailer\n<< /Root 1 0 R /Size 6 >>\nstartxref\n$table\n%%EOF\n")
        }.toByteArray()
    }

    @Test fun rotatedExportKeepsExistingNoteAndUprightText() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("rotated", ".pdf", context.cacheDir)
        val output = File.createTempFile("annotated", ".pdf", context.cacheDir)
        try {
            val original = rotatedPage()
            source.writeBytes(original)
            val box = PdfTextBox("rotated", 0, Rect(.1f, .1f, .9f, .45f),
                "TTTT", Color.Black, Color.Transparent, .045f)
            val mark = PdfUserHighlight(pageIndex = 0, bounds = listOf(RectF(420f, 160f, 540f, 40f)),
                color = PdfHighlightColor.YELLOW, text = "Mark", range = 0 to 4)
            output.outputStream().use { stream ->
                runBlocking {
                    PdfiumAnnotationExporter.exportAnnotatedPdf(context, Uri.fromFile(source), stream,
                        null, emptyMap(), textBoxes = listOf(box), highlights = listOf(mark))
                }
            }
            check(source.readBytes().contentEquals(original))
            if (InstrumentationRegistry.getArguments().getString("keepFixture") == "true") {
                output.copyTo(File(context.cacheDir, "rotated-export.pdf"), overwrite = true)
            }
            val exported = output.readText(Charsets.ISO_8859_1)
            check(exported.contains("(Original note)"))
            val quad = exported.substringAfter("/QuadPoints").substringAfter('[').substringBefore(']')
                .trim().split(Regex("""\s+""")).map { it.toFloat() }
            val expected = listOf(420, 160, 540, 160, 420, 40, 540, 40)
            check(quad.size == expected.size && quad.indices.all { kotlin.math.abs(quad[it] - expected[it]) < .01f })

            PdfRenderer(ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                renderer.openPage(0).use { page ->
                    check(page.width == 400 && page.height == 600)
                    val bitmap = Bitmap.createBitmap(400, 600, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val rows = (60..180).map { y -> (40..180).count { x ->
                        android.graphics.Color.red(bitmap.getPixel(x, y)) < 128
                    } }
                    val top = rows.indexOfFirst { it > 4 }
                    check(top >= 0 && top + 14 < rows.size && rows.subList(top, top + 4).max() > 2 * rows[top + 14])
                    bitmap.recycle()
                }
            }
        } finally {
            source.delete()
            output.delete()
        }
    }

    @Test fun rotatedCropKeepsRawHighlightAndInkCoordinatesAndVisibleText() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("cropped", ".pdf", context.cacheDir)
        val output = File.createTempFile("marked", ".pdf", context.cacheDir)
        try {
            val original = rotatedPage(cropped = true)
            source.writeBytes(original)
            val box = PdfTextBox("crop", 0, Rect(.1f, .1f, .9f, .45f),
                "TTTT", Color.Black, Color.Transparent, .045f)
            val mark = PdfUserHighlight(pageIndex = 0, bounds = listOf(RectF(520.25f, 240.5f, 640.25f, 120.5f)),
                color = PdfHighlightColor.YELLOW, text = "Mark", range = 0 to 4)
            val ink = PdfAnnotation(
                type = AnnotationType.INK, inkType = InkType.PEN, pageIndex = 0,
                points = listOf(PdfPoint(.25f, .75f), PdfPoint(.5f, .5f)),
                color = Color.Red, strokeWidth = .01f, id = "ink",
            )
            output.outputStream().use { stream ->
                runBlocking {
                    PdfiumAnnotationExporter.exportAnnotatedPdf(context, Uri.fromFile(source), stream,
                        null, mapOf(0 to listOf(ink)), textBoxes = listOf(box), highlights = listOf(mark))
                }
            }
            check(source.readBytes().contentEquals(original))
            val exported = output.readText(Charsets.ISO_8859_1)
            fun checkCoordinates(key: String, vararg expected: Float) {
                check(key in exported)
                val values = exported.substringAfter(key).substringAfter('[').substringBefore(']')
                    .trim().removePrefix("[").trim().split(Regex("""\s+""")).map { it.toFloat() }
                check(values.size == expected.size && values.indices.all { kotlin.math.abs(values[it] - expected[it]) < .01f }) {
                    "$key coordinates $values"
                }
            }
            checkCoordinates("/QuadPoints", 520.25f, 240.5f, 640.25f, 240.5f, 520.25f, 120.5f, 640.25f, 120.5f)
            checkCoordinates("/InkList", 550.25f, 180.5f, 400.25f, 280.5f)
            PdfRenderer(ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                renderer.openPage(0).use { page ->
                    check(page.width == 400 && page.height == 600)
                    val bitmap = Bitmap.createBitmap(400, 600, Bitmap.Config.ARGB_8888)
                    try {
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        check((60..180).any { y -> (40..180).count { x ->
                            android.graphics.Color.red(bitmap.getPixel(x, y)) < 128
                        } > 4 }) { "Text moved outside the cropped viewport" }
                    } finally { bitmap.recycle() }
                }
            }
        } finally {
            source.delete()
            output.delete()
        }
    }

    @Test fun insertedPagesBelongOnlyToTheExportedCopy() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("original", ".pdf", context.cacheDir)
        val output = File.createTempFile("new-copy", ".pdf", context.cacheDir)
        try {
            val original = rotatedPage()
            source.writeBytes(original)
            val uri = Uri.fromFile(source)
            for (alias in listOf(uri, uri.buildUpon().fragment("alias").build())) {
                val failure = runCatching { PdfiumAnnotationExporter.openNewCopy(context, uri, alias).close() }
                check(failure.exceptionOrNull() is java.io.IOException)
                check(source.readBytes().contentEquals(original))
            }
            val layout = listOf(VirtualPage.BlankPage("first", 320, 480, true),
                VirtualPage.PdfPage(0), VirtualPage.BlankPage("last", 500, 700, true))
            val box = PdfTextBox("inserted", 0, Rect(.1f, .1f, .9f, .45f),
                "Harbor", Color.Black, Color.Transparent, .06f)
            runBlocking {
                PdfiumAnnotationExporter.exportAnnotatedPdf(context, uri,
                    PdfiumAnnotationExporter.openNewCopy(context, uri, Uri.fromFile(output)),
                    layout, emptyMap(), textBoxes = listOf(box))
            }
            check(original.contentEquals(source.readBytes()))
            if (InstrumentationRegistry.getArguments().getString("keepFixture") == "true") {
                output.copyTo(File(context.cacheDir, "inserted-export.pdf"), overwrite = true)
            }
            PdfRenderer(ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                check(renderer.pageCount == 3)
                renderer.openPage(0).use { page ->
                    check(page.width == 320 && page.height == 480)
                    val bitmap = Bitmap.createBitmap(320, 480, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    check((48..180).any { y -> (30..240).any { x ->
                        android.graphics.Color.red(bitmap.getPixel(x, y)) < 100
                    } })
                    bitmap.recycle()
                }
                renderer.openPage(1).use { check(it.width == 400 && it.height == 600) }
                renderer.openPage(2).use { check(it.width == 500 && it.height == 700) }
            }
            val plain = java.io.ByteArrayOutputStream()
            runBlocking {
                PdfiumAnnotationExporter.exportAnnotatedPdf(context, uri, plain, layout, emptyMap())
            }
            output.writeBytes(plain.toByteArray())
            PdfRenderer(ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_ONLY)).use {
                check(it.pageCount == 3)
            }
            check(source.readBytes().contentEquals(original))
        } finally {
            source.delete()
            output.delete()
        }
    }
}
