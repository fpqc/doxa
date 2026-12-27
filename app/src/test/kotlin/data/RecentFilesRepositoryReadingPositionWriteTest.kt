package io.github.fpqc.doxa.data

import android.net.Uri
import androidx.room.Room
import io.github.fpqc.doxa.pdf.pdfPositionRow
import io.github.fpqc.doxa.FileType
import io.github.fpqc.doxa.paginatedreader.Locator
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Exercises the real Room database so the progress/legacy split is verified end to end: a page turn
 * must not touch the 33-column library row, and the close-time mirror must copy it exactly once.
 */
@RunWith(RobolectricTestRunner::class)
class RecentFilesRepositoryReadingPositionWriteTest {

    private lateinit var db: AppDatabase
    private lateinit var books: RecentFileDao
    private lateinit var progress: ReadingProgressDao
    private lateinit var repository: RecentFilesRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        books = db.recentFileDao()
        progress = db.readingProgressDao()
        repository = RecentFilesRepository(RuntimeEnvironment.getApplication(), db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun tabReopenReadsLatestAuthoredPointAfterOutgoingMirror() = runTest {
        books.insertOrUpdateFile(book())
        suspend fun save(offset: Int) {
            val row = io.github.fpqc.doxa.SourceResume.authored(io.github.fpqc.doxa.epub.SourcePoint(0, offset))
            assertTrue(repository.updateEpubReadingPosition("book-1", row.locator, row.cfi, offset / 34f))
        }
        suspend fun reopen() = io.github.fpqc.doxa.SourceResume.read(repository.getFileByBookId("book-1"))
        save(0)
        assertTrue(repository.mirrorReadingProgressToRecentFiles("book-1"))
        save(2313)
        assertEquals(0, reopen()?.locator?.charOffset)
        assertTrue(repository.mirrorReadingProgressToRecentFiles("book-1"))
        val restored = requireNotNull(reopen())
        assertEquals(io.github.fpqc.doxa.epub.SourcePoint(0, 2313),
            io.github.fpqc.doxa.SourceResume.seed(restored.locator, restored.cfi))
    }

    @Test
    fun `pdf position write still updates the library row`() = runTest {
        books.insertOrUpdateFile(book())

        assertTrue(repository.updatePdfReadingPosition("book-1", page = 7, progress = 12.5f))

        val saved = books.getFileByBookId("book-1")!!
        assertEquals(7, saved.lastPage)
        assertEquals(12.5f, saved.progressPercentage)
        assertNull(progress.getByBookId("book-1"))
    }

    @Test
    fun `text view mirrors progress while both resume positions remain independent`() = runTest {
        val source = book().copy(type = FileType.PDF, lastPage = 7, progressPercentage = 12.5f)
        val text = book().copy(bookId = "book-1_reflow", uriString = "content://books/text")
        books.insertOrUpdateFile(source)
        val locator = Locator(chapterIndex = 2, blockIndex = 11, charOffset = 3)
        assertFalse(repository.updateEpubReadingPosition(text.bookId, locator, null, 64f))
        assertEquals(source, books.getFileByBookId(source.bookId))

        books.insertOrUpdateFile(text)
        assertTrue(repository.updateEpubReadingPosition(text.bookId, locator, null, 64f))
        val written = progress.getByBookId(text.bookId)!!
        val saved = books.getFileByBookId(source.bookId)!!
        assertTrue(saved.readingPositionModifiedTimestamp > source.timestamp)
        assertEquals(source.copy(
            progressPercentage = 64f,
            readingPositionModifiedTimestamp = written.readingPositionModifiedTimestamp,
        ), saved)
        assertNull(progress.getByBookId(source.bookId))

        assertTrue(repository.updatePdfReadingPosition(source.bookId, 8, 90f))
        assertTrue(repository.mirrorReadingProgressToRecentFiles(text.bookId))
        assertEquals(written, progress.getByBookId(text.bookId))
        assertEquals(64f, books.getFileByBookId(text.bookId)!!.progressPercentage)
        assertEquals(90f, books.getFileByBookId(source.bookId)!!.progressPercentage)
    }

    @Test
    fun `epub position write touches only the progress table`() = runTest {
        books.insertOrUpdateFile(book())
        val locator = Locator(chapterIndex = 4, blockIndex = 11, charOffset = 3)

        assertTrue(
            repository.updateEpubReadingPosition(
                bookId = "book-1",
                locator = locator,
                positionCfi = "/4/11:3",
                progress = 33f
            )
        )

        val written = progress.getByBookId("book-1")!!
        assertEquals("doxa:source-block:1:4:11:3:/4/11:3", written.lastPositionCfi)
        assertEquals(4, written.lastChapterIndex)
        assertEquals(11, written.locatorBlockIndex)
        assertEquals(3, written.locatorCharOffset)
        assertEquals(33f, written.progressPercentage)

        // The library row is the thing that invalidates every observer. It must stay untouched.
        val libraryRow = books.getFileByBookId("book-1")!!
        assertNull(libraryRow.lastPositionCfi)
        assertNull(libraryRow.lastChapterIndex)
        assertNull(libraryRow.progressPercentage)
        assertEquals(1_000L, libraryRow.timestamp)
        assertEquals(1_000L, libraryRow.lastModifiedTimestamp)
    }

    @Test
    fun `epub position write reports a missing book when the foreign key rejects it`() = runTest {
        assertFalse(
            repository.updateEpubReadingPosition(
                bookId = "missing-book",
                locator = Locator(chapterIndex = 1, blockIndex = 0, charOffset = 0),
                positionCfi = null,
                progress = 5f
            )
        )
        assertNull(progress.getByBookId("missing-book"))
    }

    @Test
    fun `mirroring progress copies the durable row into the legacy row`() = runTest {
        books.insertOrUpdateFile(book())
        progress.upsert(
            ReadingProgressEntity(
                bookId = "book-1",
                lastChapterIndex = 2,
                lastPositionCfi = "/2/1:0",
                progressPercentage = 10f,
                locatorBlockIndex = 1,
                locatorCharOffset = 0,
                readingPositionModifiedTimestamp = 9_000L,
            )
        )

        assertTrue(repository.mirrorReadingProgressToRecentFiles("book-1"))

        val mirrored = books.getFileByBookId("book-1")!!
        assertEquals("/2/1:0", mirrored.lastPositionCfi)
        assertEquals(2, mirrored.lastChapterIndex)
        assertEquals(1, mirrored.locatorBlockIndex)
        assertEquals(0, mirrored.locatorCharOffset)
        assertEquals(10f, mirrored.progressPercentage)
        assertEquals(9_000L, mirrored.readingPositionModifiedTimestamp)
        assertEquals(1_000L, mirrored.timestamp)
        assertEquals(1_000L, mirrored.lastModifiedTimestamp)
    }

    @Test
    fun pdfPositionUsesSnapshotIdWhenAnotherRowHasTheSameUri() = runTest {
        val external = book().copy(type = FileType.PDF, lastPage = 7)
        val folder = external.copy(bookId = "folder-pdf", sourceFolderUri = "content://books", lastPage = 9)
        books.insertOrUpdateFiles(listOf(external, folder))
        val uri = Uri.parse(folder.uriString!!)
        val target = requireNotNull(repository.pdfPositionRow(folder.bookId, uri))
        assertTrue(repository.updatePdfReadingPosition(target.bookId, 24, 51f))
        assertEquals(24, books.getFileByBookId(folder.bookId)!!.lastPage)
        assertEquals(7, books.getFileByBookId(external.bookId)!!.lastPage)
        assertNull(repository.pdfPositionRow("retired", uri))
        assertNull(repository.pdfPositionRow(folder.bookId, Uri.parse("content://other/one")))
        books.insertOrUpdateFile(folder.copy(isDeleted = true))
        assertNull(repository.pdfPositionRow(folder.bookId, uri))
    }

    @Test
    fun pdfPositionAcceptsEquivalentFileEncodingOnlyForTheCapturedBook() = runTest {
        val file = book().copy(type = FileType.PDF, uriString = "file:///library/some%20book.pdf")
        books.insertOrUpdateFile(file)
        val uri = Uri.parse("file:/library/some%20book.pdf")
        assertEquals(file.bookId, repository.pdfPositionRow(file.bookId, uri)?.bookId)
        assertNull(repository.pdfPositionRow("other", uri))
        assertNull(repository.pdfPositionRow(file.bookId, Uri.parse("file:///different/some%20book.pdf")))
    }

    private fun book() = RecentFileEntity(
        bookId = "book-1",
        uriString = "content://books/one",
        type = FileType.EPUB,
        displayName = "One.epub",
        timestamp = 1_000L,
        coverImagePath = null,
        title = "One",
        author = "Author",
        lastChapterIndex = null,
        lastPage = null,
        lastPositionCfi = null,
        progressPercentage = null,
        isRecent = true,
        isAvailable = true,
        lastModifiedTimestamp = 1_000L,
        isDeleted = false,
        locatorBlockIndex = null,
        locatorCharOffset = null,
        bookmarks = null,
        sourceFolderUri = null,
        isReflowPreferred = false,
        customName = null,
        highlights = null,
        fileSize = 123L,
        seriesName = null,
        seriesIndex = null,
        description = null,
        folderTextMetadataParsed = false,
    )
}
