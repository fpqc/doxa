package io.github.fpqc.doxa.pdf

import android.content.Context
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.fpqc.doxa.epub.SingleFileImporter
import java.io.File
import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PdfReflowFootnoteTest {
    @Test
    fun footnoteDividerAndPageMarkerSurviveTextViewImport() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pdf = File.createTempFile("footnote", ".pdf", context.cacheDir)
        val html = File.createTempFile("reflow", ".html", context.cacheDir)
        try {
            val document = PdfDocument()
            try {
                val page = document.startPage(PdfDocument.PageInfo.Builder(612, 792, 1).create())
                val paint = Paint().apply { textSize = 11f }
                val text = "A body line that mentions a source"
                page.canvas.drawText(text, 60f, 524f, paint)
                page.canvas.drawText("A second line carries the paragraph on to the margin and further.", 60f, 542f, paint)
                paint.textSize = 8f
                page.canvas.drawText("1  The first note", 60f, 712f, paint)
                document.finishPage(page)
                pdf.outputStream().use { document.writeTo(it) }
            } finally {
                document.close()
            }
            assertTrue(runBlocking {
                PdfToHtmlGenerator.generateHtmlFile(context, Uri.fromFile(pdf), html) {}
            })
            val body = Jsoup.parse(html.readText()).body().html()
            val imported = Jsoup.parseBodyFragment(SingleFileImporter(context).sanitizeHtmlFragment(body))
            assertEquals("— Page 1 —", imported.select(".page-marker").text())
            val note = imported.select(".footnotes > p")
            assertEquals(body, "reflow-note-1-1", note.attr("id"))
            assertEquals(imported.body().html(), 1, imported.select(".footnotes > hr + p").size)
            assertTrue(note.text().contains("The first note"))
        } finally {
            pdf.delete()
            html.delete()
        }
    }
}
