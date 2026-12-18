package io.github.fpqc.doxa.pdf

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import io.github.fpqc.doxa.pdf.data.PdfAnnotationRepository
import io.github.fpqc.doxa.pdf.data.PdfHighlightRepository
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import io.github.fpqc.doxa.pdf.data.PdfTextBoxRepository
import io.github.fpqc.doxa.shared.pdf.SharedPdfAnnotationSessionPhase
import io.github.fpqc.doxa.shared.pdf.SharedPdfAnnotationSessionState
import io.mockk.mockk
import io.mockk.coVerify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class PdfReaderPersistenceTest {

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `removed annotations of every kind are tombstoned on the next save`() = runTest {
        val bookId = "folder/book.pdf"
        val annotationRepository = mockk<PdfAnnotationRepository>(relaxed = true)
        val textBoxRepository = mockk<PdfTextBoxRepository>(relaxed = true)
        val highlightRepository = mockk<PdfHighlightRepository>(relaxed = true)
        val persistence = PdfReaderPersistence(
            annotationRepository = annotationRepository,
            textBoxRepository = textBoxRepository,
            highlightRepository = highlightRepository,
            onBookmarksChanged = {},
            onSavePosition = { _, _, _ -> },
            onSidecarsCommitted = { _, _, _ -> },
        )
        val annotation = PdfAnnotation(
            type = AnnotationType.INK,
            pageIndex = 0,
            points = listOf(PdfPoint(0.1f, 0.2f, 1L)),
            color = Color.Black,
            strokeWidth = 3f,
            id = "ink-to-delete",
        )
        val textBox = PdfTextBox(
            id = "box-to-delete",
            pageIndex = 0,
            relativeBounds = Rect(0.1f, 0.2f, 0.3f, 0.4f),
            text = "text",
            color = Color.Black,
            backgroundColor = Color.White,
            fontSize = 0.04f,
        )
        val highlight = PdfUserHighlight(
            id = "highlight-to-delete",
            pageIndex = 0,
            bounds = emptyList(),
            color = PdfHighlightColor.GREEN,
            text = "text",
            range = 1 to 2,
        )
        persistence.recordLoadedSidecars(
            bookId = bookId,
            annotations = mapOf(0 to listOf(annotation)),
            textBoxes = listOf(textBox),
            highlights = listOf(highlight),
        )

        persistence.save(
            snapshot = PdfReaderSaveSnapshot(
                bookId = bookId,
                annotationSession = SharedPdfAnnotationSessionState(
                    bookId = bookId,
                    phase = SharedPdfAnnotationSessionPhase.READY,
                ),
                isDocumentReady = true,
                initialRestorationComplete = true,
                pdfUri = mockk(),
                annotations = emptyMap(),
                textBoxes = emptyList(),
                highlights = emptyList(),
                bookmarks = emptySet(),
                totalPages = 1,
                currentPage = 0,
                pendingRestorePage = null,
            ),
            force = false,
        )

        coVerify(exactly = 1) {
            annotationRepository.markAnnotationsDeleted(bookId, setOf("ink-to-delete"), any())
        }
        coVerify(exactly = 1) {
            annotationRepository.markAnnotationsDeleted(bookId, setOf("box-to-delete"), any())
        }
        coVerify(exactly = 1) {
            annotationRepository.markAnnotationsDeleted(bookId, setOf("highlight-to-delete"), any())
        }
        coVerify(exactly = 1) {
            annotationRepository.saveAnnotations(bookId, emptyMap())
        }
        coVerify(exactly = 1) {
            textBoxRepository.saveTextBoxes(bookId, emptyList())
        }
        coVerify(exactly = 1) {
            highlightRepository.saveHighlights(bookId, emptyList())
        }
    }
}
