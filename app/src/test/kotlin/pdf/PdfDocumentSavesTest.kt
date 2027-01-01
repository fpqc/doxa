package io.github.fpqc.doxa.pdf

import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import io.github.fpqc.doxa.shared.pdf.SharedPdfAnnotationSessionState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test fun remapAndConversionCannotOverlapOrReplayAfterCancellation() = runTest {
        val mounted = PdfDocumentSaves(this, mutableStateOf(snapshot("A", 0)), mockk())
        val other = PdfDocumentSaves(this, mutableStateOf(snapshot("B", 0)), mockk())
        val entered = CompletableDeferred<Unit>()
        val hold = CompletableDeferred<Unit>()
        val insert = mounted.launchPageEdit(this, { true }) {
            entered.complete(Unit)
            hold.await()
        }
        entered.await()
        assertTrue(mounted.pageMutationActive)
        var converted = false
        mounted.launchPageMutation(this) { converted = true }.join()
        assertFalse(converted)
        var otherEdited = false
        other.launchPageMutation(this) { otherEdited = true }.join()
        assertTrue(otherEdited)
        val requested = mutableListOf<String>()
        val second = mounted.launchPageEdit(this, { true }) { requested += "second" }
        val third = mounted.launchPageEdit(this, { true }) { requested += "third" }
        var current = true
        val stale = mounted.launchPageEdit(this, { current }) { requested += "stale" }
        kotlinx.coroutines.yield()
        assertTrue(requested.isEmpty())
        current = false
        insert.cancel()
        insert.join()
        second.join()
        third.join()
        stale.join()
        org.junit.Assert.assertEquals(listOf("second", "third"), requested)
        assertFalse(mounted.pageMutationActive)
        assertFalse(converted)
        mounted.launchPageMutation(this) { converted = true }.join()
        assertTrue(converted)
        assertFalse(mounted.pageMutationActive)
    }

    @Test fun queuedSaveKeepsItsPageWhileLifecycleChecksTheLatestPage() = runTest {
        val writer = mockk<PdfReaderPersistence>(relaxed = true)
        val first = snapshot("A", 0)
        val latest = mutableStateOf(first)
        val saves = PdfDocumentSaves(this, latest, writer)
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

    @Test fun queuedLifecycleFlushKeepsOldWriterAndLastPageEvenWhenUriIsShared() = runTest {
        val writerA = mockk<PdfReaderPersistence>(relaxed = true)
        val writerB = mockk<PdfReaderPersistence>(relaxed = true)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        coEvery { writerA.save(any(), true) } coAnswers {
            started.complete(Unit)
            release.await()
        }
        val first = mutableStateOf(snapshot("A", 2))
        val next = mutableStateOf(snapshot("B", 13))
        val active = mutableStateOf(PdfDocumentSaves(this, first, writerA))
        val pending = active.value.flushIfSettled()!!
        first.value = first.value.copy(currentPage = 3)
        active.value = PdfDocumentSaves(this, next, writerB)
        started.await()
        active.value.flush().join()
        release.complete(Unit)
        pending.join()
        coVerify(exactly = 1) { writerA.save(first.value, true) }
        coVerify(exactly = 1) { writerB.save(next.value, true) }
        coVerify(exactly = 0) { writerA.save(next.value, any()) }
    }
}
