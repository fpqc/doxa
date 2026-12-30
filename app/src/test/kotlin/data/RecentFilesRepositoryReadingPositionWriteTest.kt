package io.github.fpqc.doxa.data

import android.net.Uri
import androidx.room.Room
import io.github.fpqc.doxa.pdf.pdfPositionRow
import io.github.fpqc.doxa.FileType
import io.github.fpqc.doxa.SourceResume
import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.tts.TaskRemovalResume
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
    fun populatedV41UpgradeKeepsNewPdfAndRestoredEpubPositionsOnClose() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val name = "position-upgrade-${System.nanoTime()}.db"
        fun open() = AppDatabase.libraryBuilder(context, name).allowMainThreadQueries().build()
        val epub = book().copy(
            lastChapterIndex = 4, lastPositionCfi = "/4/8:5", locatorBlockIndex = 3,
            locatorCharOffset = 5, bookmarks = """[{"id":"B"}]""", highlights = """[{"id":"H"}]""",
            progressPercentage = 20f, readingPositionModifiedTimestamp = 900L
        )
        val pdf = book().copy(
            bookId = "pdf", type = FileType.PDF, uriString = "content://books/pdf",
            lastPage = 7, progressPercentage = 20f, readingPositionModifiedTimestamp = 900L
        )
        try {
            val old = open()
            try {
                old.recentFileDao().insertOrUpdateFiles(listOf(epub, pdf))
                // Reconstruct v41 by removing the v42 library indexes and v43 progress table.
                old.openHelper.writableDatabase.apply {
                    execSQL("INSERT INTO shelves VALUES ('s','Shelf',0,NULL,100,101,0)")
                    execSQL("INSERT INTO book_shelf_cross_ref VALUES ('book-1','s',100)")
                    execSQL("INSERT INTO tags VALUES ('t','Tag',NULL,100)")
                    execSQL("INSERT INTO book_tag_cross_ref VALUES ('book-1','t')")
                    execSQL("DROP INDEX index_recent_files_isDeleted_timestamp")
                    execSQL("DROP INDEX index_recent_files_uriString")
                    execSQL("DROP INDEX index_recent_files_sourceFolderUri")
                    execSQL("DROP TABLE reading_progress")
                    version = 41
                }
            } finally {
                old.close()
            }
            val upgraded = open()
            try {
                val files = upgraded.recentFileDao()
                val store = RecentFilesRepository(context, upgraded)
                assertEquals(epub, files.getFileByBookId(epub.bookId))
                assertEquals(pdf, files.getFileByBookId(pdf.bookId))
                assertEquals(20f, upgraded.readingProgressDao().getByBookId(pdf.bookId)?.progressPercentage)
                val restored = epub.copy(
                    lastChapterIndex = 9, lastPositionCfi = "/9/4:17", locatorBlockIndex = 1,
                    locatorCharOffset = 17, progressPercentage = 74f, readingPositionModifiedTimestamp = 5000L
                )
                files.insertOrUpdateFile(restored)
                files.updatePdfReadingPosition(pdf.bookId, 50, 74f, 5000L)
                assertEquals(restored.toRecentFileItem(), store.getFileForReading(epub.bookId))
                assertFalse(store.mirrorReadingProgressToRecentFiles(epub.bookId))
                assertFalse(store.mirrorReadingProgressToRecentFiles(pdf.bookId))
                assertEquals(restored, files.getFileByBookId(epub.bookId))
                assertEquals(pdf.copy(lastPage = 50, progressPercentage = 74f, readingPositionModifiedTimestamp = 5000L),
                    files.getFileByBookId(pdf.bookId))
                val sql = upgraded.openHelper.readableDatabase
                for (table in listOf("book_shelf_cross_ref", "book_tag_cross_ref")) {
                    sql.query("SELECT bookId FROM $table").use { rows ->
                        assertTrue(rows.moveToFirst())
                        assertEquals(epub.bookId, rows.getString(0))
                    }
                }
                sql.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
            } finally {
                upgraded.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun sameMillisecondRewindSurvivesAnUnrelatedMetadataUpdate() = runTest {
        books.insertOrUpdateFile(book().copy(locatorCharOffset = 117, progressPercentage = 75f,
            readingPositionModifiedTimestamp = 900L))
        progress.upsert(ReadingProgressEntity("book-1", locatorCharOffset = 5, progressPercentage = 20f,
            readingPositionModifiedTimestamp = 900L))
        books.updateCustomName("book-1", "New name", 25_000L)
        assertTrue(repository.mirrorReadingProgressToRecentFiles("book-1"))
        val saved = checkNotNull(books.getFileByBookId("book-1"))
        assertEquals(5, saved.locatorCharOffset)
        assertEquals(20f, saved.progressPercentage)
        assertEquals("New name", saved.customName)
        assertEquals(25_000L, saved.lastModifiedTimestamp)
    }

    @Test
    fun dirtyExitOpensAtTheSamePointBeforeAndAfterStartupMirrorsProgress() = runTest {
        val stale = book().copy(
            lastChapterIndex = 1, lastPositionCfi = "doxa:source-text:1:1:2",
            locatorBlockIndex = 0, locatorCharOffset = 2, progressPercentage = 3f,
            readingPositionModifiedTimestamp = 1000L
        )
        books.insertOrUpdateFile(stale)
        progress.upsert(ReadingProgressEntity(
            stale.bookId, lastChapterIndex = 3, lastPositionCfi = "doxa:source-text:1:3:412",
            locatorBlockIndex = 0, locatorCharOffset = 412, progressPercentage = 50f,
            readingPositionModifiedTimestamp = 3000L
        ))

        // The process died after a page save but before the close-time mirror.
        // A speech checkpoint between these saves should no longer win.
        val before = requireNotNull(repository.getFileForReading(stale.bookId))
        assertEquals(SourceResume.authored(SourcePoint(3, 412)), SourceResume.read(before))
        assertNull(TaskRemovalResume.decode("2000:1:11", before.readingPositionModifiedTimestamp))
        assertEquals(SourceResume.authored(SourcePoint(1, 11)),
            TaskRemovalResume.decode("4000:1:11", before.readingPositionModifiedTimestamp))
        assertEquals(stale, books.getFileByBookId(stale.bookId))

        assertEquals(1, books.mirrorNewerReadingProgress())
        assertEquals(before, books.getFileByBookId(stale.bookId)?.toRecentFileItem())
        assertEquals(before, repository.getFileForReading(stale.bookId))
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
