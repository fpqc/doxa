package io.github.fpqc.doxa.pdf

import android.content.ContextWrapper
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.pdf.data.PdfAnnotationRepository
import io.github.fpqc.doxa.pdf.data.PdfHighlightRepository
import io.github.fpqc.doxa.pdf.data.PdfTextBoxRepository
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfLegacyConversionDeviceTest {
    @Test fun measuredPagesReopenAsTextBoxesWithOriginalPageNumbers() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val root = Files.createTempDirectory(app.cacheDir.toPath(), "pdf-legacy-").toFile()
        val context = object : ContextWrapper(app) {
            override fun getFilesDir(): File = root
        }
        try {
            val book = "legacy"
            val rich = PdfRichTextRepository(context)
            val source = GlobalRichDocument("Alpha" + PAGE_BREAK_CHAR + "日本語")
            rich.save(book, source)
            withContext(Dispatchers.Main) {
                val controller = RichTextController(rich, this, book)
                controller.load()
                // Use Android's font resolver and the production pagination engine, not synthetic ranges.
                val density = Density(app)
                val measurer = TextMeasurer(createFontFamilyResolver(app), LocaleList.current, density, LayoutDirection.Ltr)
                val pages = TextPaginationEngine().paginate(
                    controller.globalTextFieldValue.annotatedString, 800f, 1200f, measurer, density, 80f, 96f,
                )
                val boxes = legacyBoxReplacement(
                    requireNotNull(controller.snapshotDocument()), pages, emptyList(), 2,
                ) { IntSize(800, 1200) }
                val persistence = PdfReaderPersistence(
                    PdfAnnotationRepository(context), PdfTextBoxRepository(context), PdfHighlightRepository(context),
                    onBookmarksChanged = {}, onSavePosition = { _, _, _, _, _ -> }, onSidecarsCommitted = { _, _, _ -> },
                )
                persistence.recordLoadedSidecars(book, emptyMap(), emptyList(), emptyList())
                persistence.convertLegacy(book, controller, source, emptyList(), boxes, { true }, {})
            }
            val reopened = PdfTextBoxRepository(context).loadTextBoxes(book)
            assertEquals(listOf(0 to "Alpha", 1 to "日本語"), reopened.map { it.pageIndex to it.text })
            assertEquals(GlobalRichDocument(), PdfRichTextRepository(context).load(book))
        } finally {
            root.deleteRecursively()
        }
    }
}
