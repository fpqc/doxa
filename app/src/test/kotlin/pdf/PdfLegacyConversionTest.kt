package io.github.fpqc.doxa.pdf

import android.content.Context
import io.github.fpqc.doxa.data.writeJsonAtomically
import io.github.fpqc.doxa.shared.pdf.SharedPdfRichTextSerializer
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntSize
import io.github.fpqc.doxa.pdf.data.PdfAnnotationRepository
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import io.github.fpqc.doxa.pdf.data.PdfTextBoxRepository
import io.github.fpqc.doxa.shared.pdf.SharedPdfAnnotationSessionPhase
import io.github.fpqc.doxa.shared.pdf.SharedPdfAnnotationSessionState
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Before
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class PdfLegacyConversionTest {
    @Before fun setup() { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    @After fun cleanup() { Dispatchers.resetMain() }

    private val source = GlobalRichDocument(text = "Alpha\nBeta")
    private val book = "legacy"
    private val context = mockk<Context>().also {
        every { it.filesDir } returns File("build/test-tmp/pdf-reader/convert-" + System.nanoTime()).apply { mkdirs() }
    }
    private val rich = PdfRichTextRepository(context)
    private val boxes = PdfTextBoxRepository(context)
    private val annotations = mockk<PdfAnnotationRepository>(relaxed = true)
    private val persistence = PdfReaderPersistence(
        annotations, boxes, mockk(relaxed = true), {}, { _, _, _, _, _ -> }, { _, _, _ -> },
    ).apply { recordLoadedSidecars(book, emptyMap(), emptyList(), emptyList()) }

    private fun replacement(existing: List<PdfTextBox> = emptyList(), end: Int = source.text.length) =
        legacyBoxReplacement(
            source, listOf(PageTextLayout(0, AnnotatedString(source.text), 0, end, 1000f)), existing, 1,
        ) { IntSize(800, 1200) }

    @Test
    fun incompleteLayoutOrEditedRetryCannotRetireSource() {
        assertThrows(IllegalStateException::class.java) { replacement(end = 0) }
        assertThrows(IllegalStateException::class.java) { replacement(end = 5) }
        val done = replacement()
        assertSame(done, replacement(done))
        assertThrows(IllegalStateException::class.java) { replacement(done.map { it.copy(text = "edit") }) }
    }

    @Test
    fun boxesAreReadableBeforeClearAndOldFlushCannotDeleteThem() = runTest {
        rich.save(book, source)
        val controller = RichTextController(rich, backgroundScope, book).apply { load() }
        val result = replacement()
        var published = false
        persistence.convertLegacy(book, controller, source, emptyList(), result, { true }) {
            assertEquals(source, controller.snapshotDocument())
            published = true
        }
        assertTrue(published)
        assertEquals(GlobalRichDocument(), rich.load(book))
        assertEquals(result, boxes.loadTextBoxes(book))
        val old = PdfReaderSaveSnapshot(
            bookId = book, annotationSession = SharedPdfAnnotationSessionState(
                bookId = book, phase = SharedPdfAnnotationSessionPhase.READY,
            ),
            isDocumentReady = true, initialRestorationComplete = true, pdfUri = mockk(),
            annotations = emptyMap(), textBoxes = emptyList(), highlights = emptyList(),
            bookmarks = emptySet(), totalPages = 0, currentPage = 0, pendingRestorePage = null,
        )
        PdfDocumentSaves(this, androidx.compose.runtime.mutableStateOf(old), persistence).flush().join()
        assertEquals(GlobalRichDocument(), rich.load(book))
        assertEquals(result, boxes.loadTextBoxes(book))
        // Simulate an independent old mount that never had the converted IDs.
        boxes.saveTextBoxes(book, emptyList(), emptySet())
        assertEquals(result, boxes.loadTextBoxes(book))
        coVerify(exactly = 0) { annotations.markAnnotationsDeleted(any(), any(), any()) }
        persistence.save(old.copy(boxEpoch = persistence.boxEpoch), true)
        assertTrue(boxes.loadTextBoxes(book).isEmpty())
    }

    @Test
    fun switchedDocumentAfterWriteKeepsBothCopiesAndRetryReusesBoxes() = runTest {
        rich.save(book, source)
        val controller = RichTextController(rich, backgroundScope, book).apply { load() }
        var checks = 0
        val result = replacement()
        val failure = runCatching {
            persistence.convertLegacy(book, controller, source, emptyList(), result, { ++checks == 1 }) {
                error("published to wrong document")
            }
        }.exceptionOrNull()
        assertNotNull(failure)
        assertEquals(source, rich.load(book))
        val retry = boxes.loadTextBoxes(book)
        assertEquals(result, retry)
        persistence.convertLegacy(book, controller, source, retry, replacement(retry), { true }) {}
        assertEquals(result, boxes.loadTextBoxes(book))
        assertEquals(GlobalRichDocument(), rich.load(book))
    }

    @Test
    fun changedSourceAfterBoxCommitIsNeverCleared() = runTest {
        rich.save(book, source)
        val controller = RichTextController(rich, backgroundScope, book).apply { load() }
        val newer = GlobalRichDocument("Imported")
        val result = replacement()
        val failure = runCatching {
            persistence.convertLegacy(book, controller, source, emptyList(), result, { true }) {
                // Another writer publishes a newer version after box verification.
                rich.getFileForSync(book).writeJsonAtomically(SharedPdfRichTextSerializer.encode(newer))
            }
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertEquals(newer, rich.load(book))
        assertEquals(source, controller.snapshotDocument())
        assertEquals(result, boxes.loadTextBoxes(book))
    }

    // A minimal legacy object. Optional style flags and identity were originally absent.
    private fun oldBox(id: String, extra: String = "") = """
        {"id":"$id","pageIndex":0,"text":"retained","color":-1,"backgroundColor":0,
         "fontSize":16,"bounds":{"left":0.1,"top":0.1,"right":0.8,"bottom":0.3}$extra}
    """.trimIndent()

    @Test
    fun lossyOptionalFieldsCannotBeSilentlyDiscardedDuringConversion() = runTest {
        val file = boxes.getFileForSync(book)
        for (extra in listOf(""","isLocked":"bad"""", ""","paragraphs":[{"p":7,"a":1}]""")) {
            val raw = "[${oldBox("good")},${oldBox("bad", extra)}]"
            file.writeText(raw)
            val original = boxes.loadTextBoxes(book)
            assertEquals(2, original.size) // The ordinary tolerant reader opens both.
            val result = runCatching { boxes.installConverted(book, original, replacement(original)) }
            assertEquals(raw, file.readText())
            assertTrue(result.isFailure)
        }
    }

    @Test
    fun conversionPreservesSparseLegacyFieldsAndUnknownMetadata() = runTest {
        val file = boxes.getFileForSync(book)
        val old = oldBox("sparse", ""","futureField":123""")
        file.writeText("[$old]")
        val original = boxes.loadTextBoxes(book)
        val expected = replacement(original)
        boxes.installConverted(book, original, expected)
        assertTrue(file.readText().contains("futureField"))
        assertEquals(expected, boxes.loadTextBoxes(book))
    }

    @Test
    fun failedWriteLeavesSourceAndInvalidSidecarIntact() = runTest {
        rich.save(book, source)
        val controller = RichTextController(rich, backgroundScope, book).apply { load() }
        val file = boxes.getFileForSync(book)
        file.writeText("broken")
        val failure = runCatching {
            persistence.convertLegacy(book, controller, source, emptyList(), replacement(), { true }) {}
        }.exceptionOrNull()
        assertNotNull(failure)
        assertEquals("broken", file.readText())
        assertEquals(source, rich.load(book))
        assertEquals(source, controller.snapshotDocument())
    }
}
