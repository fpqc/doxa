package io.github.fpqc.doxa

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import io.github.fpqc.doxa.data.AndroidBookArtifactStore
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.epub.CalibreBundleResult
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.EpubParser
import io.github.fpqc.doxa.search.LibraryContentSearch
import io.mockk.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LibraryIntakeTest {
    private val uri = mockk<Uri> {
        every { scheme } returns "file"
        every { path } returns null
    }
    private val resolver = mockk<ContentResolver>()
    private val context = mockk<Context> { every { contentResolver } returns resolver }
    private val store = mockk<AndroidBookStore>()
    private val artifacts = mockk<AndroidBookArtifactStore>()
    private val parser = mockk<EpubParser>()
    private val graph = mockk<AndroidAppGraph> {
        every { bookStore } returns store
        every { bookArtifactStore } returns artifacts
        every { epubParser } returns parser
    }
    private val cloud = mockk<LibrarySftp>(relaxUnitFun = true)
    private val search = mockk<LibraryContentSearch>(relaxUnitFun = true)
    private val book = EpubBook("book.epub", "Novel", "Author", "en", mockk<Bitmap>())
    private val saved = slot<RecentFileItem>()
    private val intake = LibraryIntake(context, graph, cloud, search)

    init {
        coEvery { store.getFileByBookId("id") } returns null
        coEvery { store.addRecentFile(capture(saved)) } just Runs
        coEvery { artifacts.saveCoverToCache(book.coverImage!!, uri) } returns "cover"
    }

    @Test fun parsedBookSkipsParserAndPublishesOnlyAfterSaving() = runBlocking {
        intake.record(uri, FileType.EPUB, "id", book, "book.epub", isRecent = true)
        val item = saved.captured
        assertEquals("Novel", item.title)
        assertEquals("cover", item.coverImagePath)
        assertTrue(item.isRecent)
        verify { parser wasNot Called }
        coVerifyOrder {
            store.addRecentFile(item)
            cloud.added(listOf("id"))
            search.indexImport(item)
        }
    }

    @Test fun metadataOnlyBatchDefersNotificationAndIndexesSavedRow() = runBlocking {
        val stream = byteArrayOf().inputStream()
        every { resolver.openInputStream(uri) } returns stream
        coEvery {
            parser.createEpubBook(stream, "id", originalBookNameHint = "book.epub", parseContent = false)
        } returns book
        val batch = mutableListOf<String>()
        intake.record(uri, FileType.EPUB, "id", customDisplayName = "book.epub", isRecent = false, batch = batch)
        assertEquals("Novel", saved.captured.title)
        assertFalse(saved.captured.isRecent)
        assertEquals(listOf("id"), batch)
        verify { cloud wasNot Called }
        coVerifyOrder { store.addRecentFile(saved.captured); search.indexImport(saved.captured) }
    }

    @Test fun bundleSkipsParserAndFolderDoesNotTriggerCloud() = runBlocking {
        val bundle = CalibreBundleResult(uri, FileType.EPUB, "Bundle", null, null, null, null, "cached")
        intake.record(uri, FileType.EPUB, "id", customDisplayName = "book.epub", isRecent = false,
            sourceFolderUri = "folder", bundleResult = bundle)
        assertEquals("Bundle", saved.captured.title)
        assertEquals("folder", saved.captured.sourceFolderUri)
        verify { listOf(parser, cloud) wasNot Called }
        verify { search.indexImport(saved.captured) }
    }

    @Test fun updatesReadLatestNameAndTimestampAfterProviderProbe() = runBlocking {
        val previous = RecentFileItem(bookId = "id", type = FileType.EPUB, uriString = "old",
            displayName = "before", timestamp = 1L, lastModifiedTimestamp = 2L)
        coEvery { store.getFileByBookId("id") } returns previous andThen
            previous.copy(displayName = "after", lastModifiedTimestamp = 3L)
        intake.record(uri, FileType.EPUB, "id", book, isRecent = true)
        assertEquals("after", saved.captured.displayName)
        assertEquals(3L, saved.captured.lastModifiedTimestamp)
        verify { cloud wasNot Called }
    }

    @Test fun failedWriteNeitherNotifiesNorIndexes() = runBlocking {
        val failure = IllegalStateException("save failed")
        coEvery { store.addRecentFile(any()) } throws failure
        val result = runCatching { intake.record(uri, FileType.EPUB, "id", book, "book.epub", true) }
        // Coroutine stack recovery can rethrow a copy with the original exception as its cause.
        val thrown = result.exceptionOrNull()
        assertTrue(thrown is IllegalStateException)
        assertTrue(thrown === failure || thrown?.cause === failure)
        verify { listOf(cloud, search) wasNot Called }
    }

    @Test fun suppliedCoverAndTitleWinWhileMissingAuthorComesFromParsedBook() = runBlocking {
        val bundle = CalibreBundleResult(uri, FileType.EPUB, "Bundle", null, "Notes", "Series", 2.0, "cached")
        intake.record(uri, FileType.EPUB, "id", book, "book.epub", true, bundleResult = bundle)
        with(saved.captured) {
            assertEquals("Bundle", title)
            assertEquals("Author", author)
            assertEquals("cached", coverImagePath)
            assertEquals("Notes", description)
            assertEquals("Series", seriesName)
        }
        verify { listOf(parser, artifacts) wasNot Called }
    }

    @Test fun failedSlideThumbnailIsAttemptedOnce() = runBlocking {
        mockkConstructor(ContentThumbnailGenerator::class)
        mockkConstructor(io.github.fpqc.doxa.pptx.PptxCoverGenerator::class)
        try {
            every { context.applicationContext } returns context
            coEvery { anyConstructed<ContentThumbnailGenerator>().generate(any(), any()) } returns null
            coEvery { anyConstructed<io.github.fpqc.doxa.pptx.PptxCoverGenerator>().generateCover(any(), any()) } returns null
            intake.record(uri, FileType.PPTX, "id", customDisplayName = "deck.pptx", isRecent = false)
            coVerify(exactly = 1) { anyConstructed<ContentThumbnailGenerator>().generate(any(), any()) }
            coVerify(exactly = 0) { anyConstructed<io.github.fpqc.doxa.pptx.PptxCoverGenerator>().generateCover(any(), any()) }
            assertEquals("deck.pptx", saved.captured.title)
            assertNull(saved.captured.coverImagePath)
        } finally {
            unmockkConstructor(ContentThumbnailGenerator::class, io.github.fpqc.doxa.pptx.PptxCoverGenerator::class)
        }
    }
}
