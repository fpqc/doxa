package io.github.fpqc.doxa.pdf

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.FileType
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfiumReaderIntegrationTest {
    @Test fun readerReopensOriginalWithNativeHandlesTextAndThumbnail() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("pdfium-reader", ".pdf", context.cacheDir)
        try {
            val pdf = PdfDocument()
            try {
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(200, 300, 1).create())
                page.canvas.drawColor(Color.WHITE)
                val paint = Paint().apply { color = Color.BLACK; textSize = 18f }
                page.canvas.drawRect(20f, 20f, 60f, 60f, paint)
                page.canvas.drawText("Harbor", 20f, 110f, paint)
                pdf.finishPage(page)
                file.outputStream().use(pdf::writeTo)
            } finally {
                pdf.close()
            }
            val original = file.readBytes()
            runBlocking {
                repeat(2) {
                    DocumentFactory.loadDocument(context, Uri.fromFile(file), FileType.PDF, null,
                        PdfiumCoreProvider.core).use { doc ->
                        assertEquals(1, doc.getPageCount())
                        // Tap handling and overlays reach native handles through the Android binding.
                        PdfiumEngineProvider.withPdfium {
                            assertTrue((doc as PdfDocumentWrapper).getNativeDocumentPointerForLockedAccess() != 0L)
                        }
                        checkNotNull(doc.openPage(0)).use { page ->
                            assertTrue(page.getNativePointer() != 0L)
                            page.openTextPage().use { text ->
                                val content = text.textPageGetText(0, text.textPageCountChars())
                                assertTrue(content.orEmpty().contains("Harbor"))
                            }
                        }
                        val thumbnail = checkNotNull(doc.renderPageThumbnail(0, 100))
                        try {
                            assertEquals(150, thumbnail.height)
                            assertEquals(Color.BLACK, thumbnail.getPixel(20, 20))
                            assertEquals(Color.WHITE, thumbnail.getPixel(80, 20))
                        } finally {
                            thumbnail.recycle()
                        }
                    }
                }
            }
            assertArrayEquals(original, file.readBytes())
        } finally {
            file.delete()
        }
    }
}
