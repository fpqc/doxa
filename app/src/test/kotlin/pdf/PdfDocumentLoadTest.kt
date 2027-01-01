package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.pdf.data.PdfTextRepository
import io.legere.pdfiumandroid.api.Bookmark
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PdfDocumentLoadTest {
    private class Document(
        val count: Int = 2,
        val outline: suspend () -> List<Bookmark> = { emptyList() },
    ) : ReaderDocument {
        var closes = 0
        val pages = mutableMapOf<Int, ReaderPage>()
        override suspend fun getPageCount() = count
        override suspend fun getTableOfContents() = outline()
        override suspend fun openPage(pageIndex: Int) = pages[pageIndex]
        override fun close() { closes++ }
    }

    private val repository = mockk<PdfTextRepository>()

    @Test
    fun cancellationDuringOutlineClosesTheUnpublishedDocument() = runTest {
        val started = CompletableDeferred<Unit>()
        val old = Document {
            started.complete(Unit)
            awaitCancellation()
        }
        val opening = launch {
            old.prepareForDisplay("old", repository, { false }, StandardTestDispatcher(testScheduler)) {
                error("Canceled document became visible")
            }
        }
        started.await()
        opening.cancelAndJoin()
        assertEquals(1, old.closes)
    }

    @Test
    fun rejectionAfterReadingRatiosClosesWithoutASecondPublication() = runTest {
        coEvery { repository.getPageRatios("old") } returns listOf(2f, 1f)
        val old = Document()
        val result = old.prepareForDisplay("old", repository, { true }, StandardTestDispatcher(testScheduler)) {
            assertEquals(listOf(2f, 1f), it.pageAspectRatios)
            assertTrue(it.isPasswordProtectedPdf)
            false
        }
        assertNull(result)
        assertEquals(1, old.closes)
    }

    @Test
    fun cancellationAfterPublicationLeavesExactlyOneCloseToTheCache() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val cache = DocumentCache(closeDispatcher = dispatcher)
        val doc = Document()
        coEvery { repository.getPageRatios("book") } returns listOf(1f, 1f)
        val opening = launch {
            val job = coroutineContext.job
            doc.prepareForDisplay("book", repository, { false }, dispatcher) {
                assertTrue(cache.accept("book", it))
                job.cancel()
                true
            }
        }
        opening.join()
        assertSame(doc, cache.get("book")?.doc)
        assertEquals(0, doc.closes)
        cache.dispose()
        testScheduler.advanceUntilIdle()
        assertEquals(1, doc.closes)
    }

    @Test
    fun refinementReplacesOnlyGeometryAndKeepsOriginalRatiosImmutable() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val cache = DocumentCache(closeDispatcher = dispatcher)
        val doc = Document()
        val page = mockk<ReaderPage>(relaxed = true)
        coEvery { page.getPageWidthPoint() } returns 200
        coEvery { page.getPageHeightPoint() } returns 100
        doc.pages[1] = page
        coEvery { repository.getPageRatios("book") } returns null
        val item = requireNotNull(doc.prepareForDisplay("book", repository, { false }, dispatcher) {
            cache.accept("book", it)
        })
        val refined = requireNotNull(item.refinePageRatios())
        assertTrue(cache.refine("book", item, refined))
        testScheduler.advanceUntilIdle()
        assertEquals(0, doc.closes)
        assertEquals(listOf(1f, 1f), item.pageAspectRatios)
        assertEquals(listOf(1f, 2f), cache.get("book")?.pageAspectRatios)
        cache.dispose()
        testScheduler.advanceUntilIdle()
        assertEquals(1, doc.closes)
    }

    private fun item(doc: Document) =
        DocumentCacheItem(doc, 2, listOf(1f, 1f), listOf(TocEntry("Title", 0, 0)), true, "Metadata")

    @Test
    fun restoringATabRetriesAnInterruptedScanAndNeverRescansTheCompletedEntry() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val cache = DocumentCache(closeDispatcher = dispatcher)
        val doc = Document()
        val page = mockk<ReaderPage>(relaxed = true)
        val started = CompletableDeferred<Unit>()
        var reads = 0
        coEvery { page.getPageWidthPoint() } coAnswers {
            if (++reads == 1) {
                started.complete(Unit)
                awaitCancellation()
            }
            200
        }
        coEvery { page.getPageHeightPoint() } returns 100
        coEvery { repository.savePageRatios("a", listOf(1f, 2f)) } returns Unit
        doc.pages[1] = page
        val estimate = item(doc)
        assertTrue(cache.accept("a", estimate))
        val updates = mutableListOf<List<Float>>()
        suspend fun resumeTab() {
            val current = requireNotNull(cache.get("a"))
            cache.finishPageRatios("a", current, repository, dispatcher, { true }) { updates.add(it) }
        }
        val opening = launch { resumeTab() }
        started.await()
        opening.cancelAndJoin()
        assertSame(estimate, cache.get("a"))
        assertTrue(updates.isEmpty())
        resumeTab()
        resumeTab()
        assertEquals(2, reads)
        assertEquals(listOf(listOf(1f, 2f)), updates)
        coVerify(exactly = 1) { repository.savePageRatios("a", listOf(1f, 2f)) }
        cache.dispose()
    }

    @Test
    fun unchangedGeometryCompletesWithoutWritingTheRepositoryOrInvalidatingThePane() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val cache = DocumentCache(closeDispatcher = dispatcher)
        val doc = Document()
        val page = mockk<ReaderPage>(relaxed = true)
        coEvery { page.getPageWidthPoint() } returns 100
        coEvery { page.getPageHeightPoint() } returns 100
        doc.pages[1] = page
        val estimate = item(doc)
        assertTrue(cache.accept("a", estimate))
        cache.finishPageRatios("a", estimate, repository, dispatcher, { true }) { error("No change") }
        assertTrue(requireNotNull(cache.get("a")).ratiosChecked)
        coVerify(exactly = 0) { repository.savePageRatios(any(), any()) }
        cache.dispose()
    }

    @Test
    fun disposingOnePaneNeverReleasesAnotherPanesHandleForTheSameBook() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val left = DocumentCache(closeDispatcher = dispatcher)
        val right = DocumentCache(closeDispatcher = dispatcher)
        val a = Document()
        val b = Document()
        assertTrue(left.accept("same", item(a)))
        assertTrue(right.accept("same", item(b)))
        left.dispose()
        left.dispose()
        testScheduler.advanceUntilIdle()
        assertEquals(1, a.closes)
        assertEquals(0, b.closes)
        assertSame(b, right.get("same")?.doc)
        right.dispose()
        testScheduler.advanceUntilIdle()
        assertEquals(1, b.closes)
    }

    @Test
    fun restoringATabProtectsItsDocumentFromLruEvictionAndLateRefinement() = runTest {
        val cache = DocumentCache(2, StandardTestDispatcher(testScheduler))
        val a = Document()
        val b = Document()
        val c = Document()
        val original = item(a)
        assertTrue(cache.accept("a", original))
        assertTrue(cache.accept("b", item(b)))
        val restored = requireNotNull(cache.get("a"))
        assertSame(original, restored)
        assertTrue(restored.isPasswordProtectedPdf)
        assertEquals("Metadata", restored.metadataTitle)
        assertEquals("Title", restored.flatTableOfContents.single().title)
        assertTrue(cache.accept("c", item(c)))
        testScheduler.advanceUntilIdle()
        assertEquals(0, a.closes)
        assertEquals(1, b.closes)
        val replacement = Document()
        assertTrue(cache.accept("a", item(replacement)))
        assertFalse(cache.refine("a", original, listOf(1f, 2f)))
        assertSame(replacement, cache.get("a")?.doc)
        testScheduler.advanceUntilIdle()
        assertEquals(1, a.closes)
        cache.dispose()
        testScheduler.advanceUntilIdle()
        assertEquals(1, replacement.closes)
        assertEquals(1, c.closes)
    }

    @Test
    fun disposalBeforePublicationRejectsACompletedDocumentAndReleasesItOnce() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val cache = DocumentCache(closeDispatcher = dispatcher)
        val doc = Document()
        coEvery { repository.getPageRatios("book") } returns listOf(1f, 1f)
        cache.dispose()
        assertNull(doc.prepareForDisplay("book", repository, { false }, dispatcher) {
            cache.accept("book", it)
        })
        assertNull(cache.get("book"))
        assertEquals(1, doc.closes)
    }

    @Test
    fun emptyDocumentCanBeRetriedAndIsReleasedOnReplacement() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val cache = DocumentCache(closeDispatcher = dispatcher)
        val empty = Document(0)
        empty.prepareForDisplay("book", repository, { false }, dispatcher) {
            cache.accept("book", it)
        }
        assertNull(cache.get("book"))
        val next = Document()
        assertTrue(cache.accept("book", DocumentCacheItem(next, 2, listOf(1f, 1f), emptyList())))
        testScheduler.advanceUntilIdle()
        assertEquals(1, empty.closes)
        assertEquals(0, next.closes)
        cache.dispose()
        testScheduler.advanceUntilIdle()
        assertEquals(1, next.closes)
    }
}
