package io.github.fpqc.doxa

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.shared.SharedImportOutcomeCounts
import io.mockk.*
import java.io.File
import java.io.InputStream
import java.util.concurrent.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LibraryImportsTest {
    private val resolver = mockk<ContentResolver>()
    private val context = mockk<Context> { every { contentResolver } returns resolver }
    private val store = mockk<AndroidBookStore>()
    private val importer = mockk<BookImporter>()
    private val graph = mockk<AndroidAppGraph> {
        every { bookStore } returns store
        every { bookImporter } returns importer
    }
    private val journal = mockk<ExternalDocuments>()
    private val intake = mockk<LibraryIntake>()
    private val cloud = mockk<LibrarySftp>()
    private val imports = LibraryImports(context, graph, journal, intake, cloud)
    private val row = RecentFileItem("id", "file:///book.epub", FileType.EPUB, "original", 1L)

    private fun source(name: String, stream: () -> InputStream? = { name.byteInputStream() }): Uri {
        val uri = mockk<Uri>()
        every { uri.scheme } returns "content"
        every { uri.path } returns name
        every { resolver.getType(uri) } returns null
        every { resolver.query(uri, null, null, null, null) } returns null
        every { resolver.openInputStream(uri) } answers { stream() }
        return uri
    }

    init {
        coEvery { journal.beforeReimport(any()) } returns true
        coEvery { store.getFileByBookId(any()) } returns null
    }

    @Test fun duplicateAndUnsupportedReadProviderOnlyOnce() = runBlocking {
        val duplicate = source("again.epub")
        val unknown = source("unsupported.zzz")
        val renamed = row.copy(displayName = "changed during probe")
        coEvery { store.getFileByBookId(any()) } returnsMany listOf(row, renamed, null)
        coEvery { importer.restoreOriginal(row, duplicate, FileType.EPUB, store) } returns null
        assertSame(renamed, (imports.prepare(duplicate) as PreparedBook.Duplicate).item)
        assertSame(PreparedBook.Unsupported, imports.prepare(unknown))
        for (uri in listOf(duplicate, unknown)) {
            verify(exactly = 1) {
                resolver.openInputStream(uri)
                resolver.getType(uri)
                resolver.query(uri, null, null, null, null)
            }
        }
        coVerify(exactly = 0) { importer.importBook(any()) }
    }

    @Test fun temporaryLookupSkipsHashAndJournal() = runBlocking {
        val uri = source("preview.pdf")
        val source = imports.describe(uri)
        assertEquals("preview.pdf", source.name)
        assertEquals(FileType.PDF, source.type)
        verify(exactly = 0) { resolver.openInputStream(any()) }
        verify { listOf(journal, store, importer) wasNot Called }
    }

    @Test fun incompleteRemovalAndFailedRestoreCannotFallThroughToNewImport() = runBlocking {
        val uri = source("book.epub")
        coEvery { journal.beforeReimport(any()) } returns false andThen true
        coEvery { store.getFileByBookId(any()) } returns row
        coEvery { importer.restoreOriginal(row, uri, FileType.EPUB, store) } throws OriginalImportFailed()
        assertSame(PreparedBook.Failed, imports.prepare(uri))
        assertSame(PreparedBook.RestoreFailed, imports.prepare(uri))
        coVerify(exactly = 0) { importer.importBook(any()) }
    }

    @Test fun mixedBatchRetainsOrderAndPublishesOnlyNewCopiesOnCallerThread() = runBlocking {
        val one = source("one.pdf")
        val duplicate = source("again.epub")
        val restored = source("recovered.epub")
        val unknown = source("unknown.zzz")
        val failed = source("bad.epub") { null }
        val two = source("two.pdf")
        val additions = mutableListOf<String>()
        val caller = Thread.currentThread()
        every { cloud.added(any()) } answers {
            assertSame(caller, Thread.currentThread())
            assertEquals(listOf("one.pdf", "two.pdf"), additions)
            assertEquals(2, firstArg<List<String>>().size)
        }
        coEvery { store.getFileByBookId(any()) } returnsMany listOf(null, row, row, row, null, null)
        coEvery { importer.restoreOriginal(row, duplicate, FileType.EPUB, store) } returns null
        coEvery { importer.restoreOriginal(row, restored, FileType.EPUB, store) } returns row
        val copy = File("/private/book.pdf")
        coEvery { importer.importBook(any()) } returns copy
        val internal = mockk<Uri>()
        coEvery {
            intake.record(internal, FileType.PDF, any(), customDisplayName = any(), isRecent = false, batch = any())
        } answers {
            additions += arg<String>(4)
            arg<MutableList<String>>(8).add(arg<String>(2))
        }
        mockkStatic(Uri::class) {
            every { Uri.fromFile(copy) } returns internal
            val counts = imports.batch(listOf(one, duplicate, restored, unknown, failed, two))
            assertEquals(SharedImportOutcomeCounts(3, 1, 1, 1), counts)
        }
        verify(exactly = 1) { cloud.added(any()) }
    }

    @Test fun cancellationStopsBeforeBatchPublication() = runBlocking {
        val uri = source("cancel.epub")
        coEvery { journal.beforeReimport(any()) } throws CancellationException("closed")
        val failure = runCatching { imports.batch(listOf(uri)) }.exceptionOrNull()
        assertTrue(failure is CancellationException)
        verify { listOf(intake, cloud) wasNot Called }
    }
}
