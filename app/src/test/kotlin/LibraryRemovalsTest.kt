package io.github.fpqc.doxa

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.epub.ImportedFileCache
import io.github.fpqc.doxa.search.LibraryContentSearch
import io.mockk.*
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryRemovalsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val context = mockk<Context>(relaxed = true)
    private val store = mockk<AndroidBookStore>(relaxUnitFun = true)
    private val graph = mockk<AndroidAppGraph>(relaxed = true) { every { bookStore } returns store }
    private val search = mockk<LibraryContentSearch>(relaxed = true)
    private val state = MutableStateFlow(ReaderScreenState())
    private val managed = RecentFileItem("local", "file:///private/local.pdf", FileType.PDF, "Local", 1L)
    private val source = managed.copy(bookId = "folder", uriString = "content://book", sourceFolderUri = "content://folder")

    private fun TestScope.owner(): LibraryRemovals {
        every { context.cacheDir } returns tmp.root
        return LibraryRemovals(context, graph, search, this, state)
    }

    private suspend fun TestScope.finishRemovals() = coroutineContext.job.children.toList().joinAll()

    @Test fun changedSelectionNeverDeletesReplacement() = runTest {
        state.value = state.value.copy(contextualActionItems = setOf(source))
        val removals = owner()
        removals.deleteSelected(listOf(managed))
        removals.deleteSelected(listOf(source.copy(uriString = "content://replacement")))
        removals.deleteSelected(listOf(source.copy(sourceFolderUri = "content://replacement")))
        finishRemovals()
        assertEquals(setOf(source), state.value.contextualActionItems)
        verify { listOf(store, search) wasNot Called }
    }

    @Test fun mixedSelectionDeletesOnlyFolderSourceAndBothSidecars() = runTest {
        val items = listOf(managed, source)
        state.value = state.value.copy(contextualActionItems = items.toSet())
        val book = mockk<Uri>()
        val tree = mockk<Uri>()
        val file = mockk<DocumentFile>()
        val root = mockk<DocumentFile>()
        val hidden = mockk<DocumentFile>()
        val visible = mockk<DocumentFile>()
        every { file.exists() } returns true
        every { file.delete() } returns true
        every { root.findFile(".folder.json") } returns hidden
        every { root.findFile("folder.json") } returns visible
        every { hidden.delete() } returns true
        every { visible.delete() } returns true
        mockkStatic(Uri::class, DocumentFile::class) {
            every { Uri.parse("content://book") } returns book
            every { Uri.parse("content://folder") } returns tree
            every { DocumentFile.fromSingleUri(context, book) } returns file
            every { DocumentFile.fromTreeUri(context, tree) } returns root
            owner().deleteSelected(listOf(managed.copy(displayName = "New title"), source))
            assertTrue(state.value.contextualActionItems.isEmpty())
            finishRemovals()
            verify(exactly = 1) { DocumentFile.fromSingleUri(any(), any()) }
            coVerifyOrder {
                search.remove("folder")
                file.delete()
                hidden.delete()
                visible.delete()
                store.deleteFilePermanently(listOf("folder"))
                store.deleteFilePermanently(listOf("local"))
                search.remove("local")
            }
        }
        assertNotNull(state.value.bannerDelivery)
    }

    @Test fun forgettingFolderIndexClearsOnlyLocalDerivedData() = runTest {
        val dir = ImportedFileCache.ensureActiveBookDir(mockk { every { cacheDir } returns tmp.root }, source.bookId)
        owner().cleanupLocal(source.bookId)
        assertFalse(dir.exists())
        coVerify {
            graph.pdfTextRepository.clearBookText("folder")
            graph.bookCacheDao.deleteEntireBookCache("folder")
            search.remove("folder")
        }
        verify { store wasNot Called }
    }

    @Test fun reflowPurgeLeavesOriginalAndOtherCachesIntact() = runTest {
        val untouched = tmp.newFile("original")
        val caches = listOf(tmp.newFolder("reflow_cache"), tmp.newFolder("reflow_images"))
        coEvery { store.getAllBookIdsForMaintenance() } returns setOf("original", "original_reflow")
        owner().clearReflowCache()
        finishRemovals()
        assertTrue(untouched.exists())
        assertTrue(caches.none(File::exists))
        coVerify(exactly = 1) { store.deleteFilePermanently(listOf("original_reflow")) }
        coVerify(exactly = 0) { search.remove("original") }
    }

    @Test fun readerDeletionRequiresExistingReflowAndFinishesAfterCleanup() = runTest {
        val removals = owner()
        val reflow = managed.copy(bookId = "local_reflow")
        coEvery { store.getFileByBookId("missing_reflow") } returns null
        coEvery { store.getFileByBookId("local_reflow") } returns reflow
        removals.deleteReflow("missing_reflow") { fail() }
        removals.deleteReflow("local") { fail() }
        var completed = false
        removals.deleteReflow("local_reflow") {
            coVerifyOrder {
                search.remove("local_reflow")
                store.deleteFilePermanently(listOf("local_reflow"))
            }
            completed = true
        }
        finishRemovals()
        assertTrue(completed)
        coVerify(exactly = 1) { store.deleteFilePermanently(any()) }
    }

    @Test fun deletingCatalogOnlyRemovesItsStreams() = runTest {
        val removed = managed.copy(bookId = "one", uriString = "opds-pse://first")
        val kept = managed.copy(bookId = "two", uriString = "opds-pse://second")
        val gone = tmp.newFolder("opds_stream_${removed.bookId.hashCode()}")
        val retained = tmp.newFolder("opds_stream_${kept.bookId.hashCode()}")
        coEvery { store.getAllFilesForSync() } returns listOf(removed, managed, kept)
        val first = mockk<Uri> { every { getQueryParameter("catalogId") } returns "first" }
        val second = mockk<Uri> { every { getQueryParameter("catalogId") } returns "second" }
        mockkStatic(Uri::class) {
            every { Uri.parse("opds-pse://first") } returns first
            every { Uri.parse("opds-pse://second") } returns second
            owner().deleteStreamedBooksForCatalog("first")
            finishRemovals()
        }
        assertTrue(retained.exists())
        assertFalse(gone.exists())
        coVerify(exactly = 1) { store.deleteFilePermanently(listOf("one")) }
        coVerify(exactly = 1) { search.remove(any()) }
    }
}
