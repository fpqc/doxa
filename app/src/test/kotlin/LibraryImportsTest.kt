package io.github.fpqc.doxa

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.shared.SharedImportOutcomeCounts
import io.mockk.*
import java.io.File
import java.io.InputStream
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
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

    private fun view(uri: Uri) = mockk<Intent> {
        every { action } returns Intent.ACTION_VIEW
        every { data } returns uri
        every { type } returns null
        every { clipData } returns null
        every { extras } returns null
        every { flags } returns 0
    }

    @Test fun slowMappedAndFallbackViewsCannotReplaceANewerOpen() = runBlocking {
        val caller = Thread.currentThread()
        mockkStatic(Uri::class) {
            for (name in listOf("known.pdf", "unknown.xyz")) {
                val uri = source(name)
                val intent = view(uri)
                val path = "content://books/$name"
                every { uri.lastPathSegment } returns name
                every { uri.toString() } returns path
                every { Uri.parse(path) } returns uri
                val reader = MutableStateFlow(ReaderScreenState())
                val pending = PendingReaderOpens(reader)
                val old = pending.beginImport(temporary = false)
                val started = CompletableDeferred<Thread>()
                val release = java.util.concurrent.CountDownLatch(1)
                every { resolver.getType(uri) } answers {
                    started.complete(Thread.currentThread())
                    release.await(10, java.util.concurrent.TimeUnit.SECONDS)
                    null
                }
                val result = async { imports.resolveIntent(intent, old) }
                val newer = try {
                    assertNotSame(caller, kotlinx.coroutines.withTimeout(10_000) { started.await() })
                    pending.beginImport(temporary = true)
                } finally {
                    release.countDown()
                }
                assertTrue(result.await().isEmpty())
                assertTrue(newer.isCurrent())
                assertTrue(reader.value.isTemporaryExternalOpen)
                assertEquals(listOf(uri), imports.resolveIntent(intent, newer))
                assertTrue(newer.finishImport())
                if (name.endsWith(".pdf")) verify { Uri.parse(path) }
                else verify(exactly = 0) { Uri.parse(path) }
            }
        }
    }

    @Test fun unreadableHandoffEndsOnlyItsOwnImport() = runBlocking {
        val intent = view(source("book.pdf"))
        every { intent.data } returns null
        every { intent.clipData } throws IllegalArgumentException("bad clip")
        every { context.getString(R.string.error_import_file_failed) } returns "Import failed"
        val reader = MutableStateFlow(ReaderScreenState())
        val pending = PendingReaderOpens(reader)
        assertTrue(imports.resolveIntent(intent, pending.beginImport(false)).isEmpty())
        assertFalse(reader.value.isLoading)
        assertEquals("Import failed", reader.value.errorMessage)
        val old = pending.beginImport(false)
        val newer = pending.beginImport(true)
        assertTrue(imports.resolveIntent(intent, old).isEmpty())
        assertTrue(newer.isCurrent())
        assertNull(reader.value.errorMessage)
    }

    @Test fun unsupportedSendReleasesTheSpinnerWithoutUsingViewFallback() = runBlocking {
        val uri = source("unknown.xyz")
        val intent = view(uri)
        every { intent.action } returns Intent.ACTION_SEND
        every { uri.lastPathSegment } returns "unknown.xyz"
        val reader = MutableStateFlow(ReaderScreenState())
        val pending = PendingReaderOpens(reader)
        assertTrue(imports.resolveIntent(intent, pending.beginImport(false)).isEmpty())
        assertFalse(reader.value.isLoading)
        assertFalse(pending.hasLiveLookup())
    }

    @get:org.junit.Rule val tmp = org.junit.rules.TemporaryFolder()

    private fun preparedCopy(name: String = "${java.util.UUID.randomUUID()}.pdf"): File {
        val file = File(tmp.root, "books/$name").apply {
            parentFile!!.mkdirs()
            writeText("same bytes")
        }
        every { context.filesDir } returns tmp.root
        val result = mockk<Uri> {
            every { scheme } returns "file"
            every { path } returns file.path
        }
        every { Uri.fromFile(file) } returns result
        coEvery { store.getFileByUri(any()) } returns null
        coEvery { importer.importBook(any()) } returns file
        return file
    }

    @Test fun supersededOrCancelledCopyIsNeverPublishedAndDoesNotLeakBytes() = runBlocking {
        mockkStatic(Uri::class) {
            for (cancel in listOf(false, true)) {
                val input = source("reading.pdf")
                val pending = PendingReaderOpens(MutableStateFlow(ReaderScreenState()))
                val request = pending.beginImport(false)
                val copy = preparedCopy()
                val original = File(copy.parentFile, "${java.util.UUID.randomUUID()}.pdf").apply { writeText("same bytes") }
                val writing = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                coEvery { importer.importBook(input) } coAnswers {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        writing.complete(Unit)
                        release.await()
                        copy
                    }
                }
                val job = launch { imports.openSelection(input, request, { fail() }) { error("stale handoff") } }
                writing.await()
                if (cancel) job.cancel() else pending.begin()
                release.complete(Unit)
                job.join()
                assertFalse("cancel=$cancel", copy.exists())
                assertTrue(original.exists())
            }
        }
    }

    @Test fun onlyRejectedUnpublishedCopiesCanBeDiscarded() = runBlocking {
        mockkStatic(Uri::class) {
            val input = source("reading.pdf")
            val pending = PendingReaderOpens(MutableStateFlow(ReaderScreenState()))
            suspend fun select(admitted: Boolean) =
                imports.openSelection(input, pending.beginImport(false), { fail() }) { admitted }
            val rejected = preparedCopy()
            select(false)
            assertFalse(rejected.exists())
            val admitted = preparedCopy()
            select(true)
            assertTrue(admitted.exists())
            val registered = preparedCopy()
            coEvery { store.getFileByUri(any()) } returns row
            select(false)
            assertTrue(registered.exists())
            val unknown = preparedCopy("not-generated.pdf")
            select(false)
            assertTrue(unknown.exists())
            val outside = preparedCopy("../${java.util.UUID.randomUUID()}.pdf")
            select(false)
            assertTrue(outside.exists())
        }
    }
}
