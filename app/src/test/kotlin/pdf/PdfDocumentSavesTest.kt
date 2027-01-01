package io.github.fpqc.doxa.pdf

import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import io.github.fpqc.doxa.shared.pdf.SharedPdfAnnotationSessionState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PdfDocumentSavesTest {
    private val uri = mockk<Uri>()
    private fun snapshot(book: String, page: Int) = PdfReaderSaveSnapshot(
        bookId = book, annotationSession = SharedPdfAnnotationSessionState(), pdfUri = uri,
        isDocumentReady = true, initialRestorationComplete = false,
        currentPage = page, pendingRestorePage = null, totalPages = 30,
        annotations = emptyMap(), textBoxes = emptyList(), highlights = emptyList(), bookmarks = emptySet(),
    )

    @Test fun queuedSaveKeepsItsPageWhileLifecycleChecksTheLatestPage() = runTest {
        val writer = mockk<PdfReaderPersistence>(relaxed = true)
        val first = snapshot("A", 0)
        val latest = mutableStateOf(first)
        val saves = PdfDocumentSaves(this, latest, writer, null)
        assertNull(saves.flushIfSettled())
        val queued = saves.save(false)
        latest.value = first.copy(currentPage = 7)
        queued.join()
        coVerify(exactly = 1) { writer.save(first, false) }
        val resumed = saves.flushIfSettled()
        assertNotNull(resumed)
        resumed!!.join()
        coVerify(exactly = 1) { writer.save(first.copy(currentPage = 7), true) }
        latest.value = first.copy(initialRestorationComplete = true)
        saves.flushIfSettled()!!.join()
        coVerify(exactly = 1) { writer.save(first.copy(initialRestorationComplete = true), true) }
    }

    @Test fun switchDuringRichTextFlushKeepsOldWriterAndLastPageEvenWhenUriIsShared() = runTest {
        val writerA = mockk<PdfReaderPersistence>(relaxed = true)
        val writerB = mockk<PdfReaderPersistence>(relaxed = true)
        val rich = mockk<RichTextController>()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        coEvery { rich.saveImmediate() } coAnswers {
            started.complete(Unit)
            release.await()
        }
        val first = mutableStateOf(snapshot("A", 2))
        val next = mutableStateOf(snapshot("B", 13))
        val active = mutableStateOf(PdfDocumentSaves(this, first, writerA, rich))
        val pending = active.value.flushIfSettled()!!
        started.await()
        first.value = first.value.copy(currentPage = 3)
        active.value = PdfDocumentSaves(this, next, writerB, null)
        active.value.flush().join()
        coVerify(exactly = 0) { writerA.save(any(), any()) }
        release.complete(Unit)
        pending.join()
        coVerify(exactly = 1) { writerA.save(first.value, true) }
        coVerify(exactly = 1) { writerB.save(next.value, true) }
        coVerify(exactly = 0) { writerA.save(next.value, any()) }
    }
}
