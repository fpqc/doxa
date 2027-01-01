package io.github.fpqc.doxa.pdf

import android.content.Context
import io.github.fpqc.doxa.SummaryCacheManager
import io.github.fpqc.doxa.pdf.data.VirtualPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class PdfSummaryCacheTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val digest = "a".repeat(64)
    private val generation = "01900000-0000-7000-8000-000000000001"

    @Test
    fun sameTitleAndLegacySummariesNeverCrossDocumentOrDeletionBoundaries() {
        val legacy = SummaryCacheManager(context)
        val first = requireNotNull(SummaryCacheManager.forPdf(context, digest))
        val second = requireNotNull(SummaryCacheManager.forPdf(context, "b".repeat(64)))
        legacy.saveSummary("Book", 1, "Chapter 2", "legacy")
        assertNull(first.getSummary("Book", 1))
        assertTrue(first.getAllSummaries("Book").isEmpty())

        first.saveSummary("Book", 1, "Page 2", "first")
        assertFalse(second.hasSummary("Book", 1))
        second.saveSummary("Book", 1, "Page 2", "second")
        assertEquals("first", first.getSummary("Renamed", 1))
        assertEquals("first", first.getAllSummaries("Renamed").single().summary)
        first.deleteSummary("Renamed", 1)
        assertFalse(first.hasSummary("Book", 1))
        assertEquals("second", second.getSummary("Book", 1))
        second.clearBookCache("Renamed")
        assertTrue(second.getAllSummaries("Book").isEmpty())
        assertEquals("Chapter 2\nlegacy", legacy.getSummary("Book", 1))
    }

    @Test
    fun sourceMovesWithOriginalPageAndBlankNeverHitsAStoredSummary() {
        val cache = requireNotNull(SummaryCacheManager.forPdf(context, digest))
        cache.saveSummary("Book", 0, "Page 1", "zero")
        cache.saveSummary("Book", 1, "Page 2", "one")
        val layout = listOf(VirtualPage.BlankPage("blank", 12, 15), VirtualPage.PdfPage(0), VirtualPage.PdfPage(1))
        fun read(display: Int) = pdfSummarySource(display, layout)?.let { cache.getSummary("Book", it) }
        assertNull(read(0))
        assertEquals("zero", read(1))
        assertEquals("one", read(2))
        assertNull(read(3))
        assertNull(pdfSummarySource(-1, emptyList()))
        assertNull(pdfSummarySource(0, listOf(VirtualPage.PdfPage(-1))))
    }

    @Test
    fun cloudRowUsesOriginalDigestAndUnrecognizedIdentitiesDisablePersistence() {
        val row = "cloud-" + "f".repeat(64) + "-" + digest + "-" + generation
        val cloud = requireNotNull(SummaryCacheManager.forPdf(context, row))
        cloud.saveSummary("Remote", 2, "Page 3", "original")
        val local = requireNotNull(SummaryCacheManager.forPdf(context, digest))
        assertEquals("original", local.getSummary("Local", 2))
        val readded = requireNotNull(SummaryCacheManager.forPdf(context, "$digest-$generation"))
        assertEquals("original", readded.getSummary("Personal SFTP", 2))
        for (id in listOf("book.pdf_421", "content://folder/" + digest, row + "-other", digest.drop(1), "")) {
            assertNull(SummaryCacheManager.forPdf(context, id))
        }
    }
}
