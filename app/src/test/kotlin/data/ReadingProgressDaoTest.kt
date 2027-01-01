package io.github.fpqc.doxa.data

import android.net.Uri
import androidx.room.Room
import androidx.room.RoomDatabase
import io.github.fpqc.doxa.shared.EpubAnnotationSerializer
import io.github.fpqc.doxa.shared.EpubBookmark
import io.github.fpqc.doxa.FileType
import io.github.fpqc.doxa.ExternalDocuments
import io.github.fpqc.doxa.ReaderScreenState
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ReadingProgressDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var books: RecentFileDao
    private lateinit var progress: ReadingProgressDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        books = db.recentFileDao()
        progress = db.readingProgressDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun unlinkReturnsOnlyBooksStillOwnedByThatFolder() = runTest {
        val repository = RecentFilesRepository(RuntimeEnvironment.getApplication(), db)
        val root = "content://one"
        val first = book().copy(bookId = "local_first.epub", sourceFolderUri = root)
        val second = book().copy(bookId = "local_second.epub", sourceFolderUri = root)
        books.insertOrUpdateFiles(listOf(first, second))
        val moved = first.copy(sourceFolderUri = "content://two", uriString = "content://two/first")
        books.insertOrUpdateFile(moved)
        assertEquals(listOf(second.bookId), repository.deleteFilesBySourceFolder(root))
        assertEquals(moved, books.getFileByBookId(first.bookId))
        assertNull(books.getFileByBookId(second.bookId))
        assertEquals(emptyList<String>(), repository.deleteFilesBySourceFolder(root))
    }

    @Test
    fun staleFolderCleanupPreservesReplacementRowsAndPrivateBytes() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val repository = RecentFilesRepository(context, db)
        val directory = java.io.File(context.filesDir, "books").apply { mkdirs() }
        val original = java.io.File.createTempFile("owned", ".epub", directory)
        try {
            original.writeText("replacement")
            val root = "content://first"
            val initial = listOf("same", "other-root", "moved", "changed", "detached").map { name ->
                book().copy(bookId = "local_$name.epub", uriString = "$root/$name", sourceFolderUri = root)
            }
            books.insertOrUpdateFiles(initial)
            val observed = repository.getFilesBySourceFolder(root)
            val replacements = listOf(
                initial[1].copy(sourceFolderUri = "content://second", uriString = "content://second/other-root"),
                initial[2].copy(uriString = "$root/new-location"),
                initial[3].copy(fileContentModifiedTimestamp = initial[3].fileContentModifiedTimestamp + 1),
                initial[4].copy(uriString = Uri.fromFile(original).toString(), sourceFolderUri = null),
            )
            books.insertOrUpdateFiles(replacements + initial.first().copy(lastPage = 42))
            val retired = repository.retireFolderBooks(root, observed)
            assertNull(books.getFileByBookId(initial.first().bookId))
            for (row in replacements) assertEquals(row, books.getFileByBookId(row.bookId))
            assertEquals("replacement", original.readText())
            assertEquals(listOf(initial.first().bookId), retired)
        } finally {
            original.delete()
        }
    }

    @Test
    fun `reflow reconciliation remains stable across launches and restores missing files`() = runTest {
        val files = kotlin.io.path.createTempDirectory("reflow-repair").toFile()
        try {
            val file = AndroidBookArtifactPaths.reflowFile(files, "book-1")
            file.parentFile!!.mkdirs()
            file.writeText("<p>Page one</p>")
            val row = book().copy(
                bookId = "book-1_reflow", type = FileType.HTML,
                uriString = Uri.fromFile(file).toString(), lastPositionCfi = "/2/4:9"
            )
            books.insertOrUpdateFile(row)
            repeat(2) {
                AndroidBackupRestoreCoordinator.reconcileDatabase(db, files)
                assertEquals(row, books.getFileByBookId(row.bookId))
            }
            check(file.delete())
            AndroidBackupRestoreCoordinator.reconcileDatabase(db, files)
            assertEquals(row.copy(isAvailable = false), books.getFileByBookId(row.bookId))

            books.insertOrUpdateFile(row.copy(uriString = null, isAvailable = false))
            file.writeText("<p>Page one</p>")
            AndroidBackupRestoreCoordinator.reconcileDatabase(db, files)
            val restored = checkNotNull(books.getFileByBookId(row.bookId))
            assertEquals(row.copy(lastModifiedTimestamp = restored.lastModifiedTimestamp), restored)
            AndroidBackupRestoreCoordinator.reconcileDatabase(db, files)
            assertEquals(restored, books.getFileByBookId(row.bookId))
        } finally {
            files.deleteRecursively()
        }
    }

    @Test
    fun `private originals follow profile transfers and late files without replacing reading data`() = runTest {
        val root = kotlin.io.path.createTempDirectory("profile-restore").toFile()
        try {
            val files = root.resolve("io.example.reader/files")
            val original = files.resolve("books/restored book.epub")
            original.parentFile!!.mkdirs()
            original.writeText("copied")
            val moved = book().copy(
                uriString = "file:///data/user/11/io.example.reader/files/books/restored%20book.epub",
                lastPositionCfi = "/2/4:9", progressPercentage = 78f, bookmarks = "[{}]", highlights = "[{}]"
            )
            val late = moved.copy(bookId = "late", uriString = "file:///data/data/io.example.reader/files/books/late.epub")
            val untouched = listOf(
                moved.copy(bookId = "removed", isAvailable = false, uriString = null),
                late.copy(bookId = "deleted", isDeleted = true),
                book().copy(bookId = "provider"),
                book().copy(bookId = "external", uriString = "file:///sdcard/books/restored%20book.epub"),
                book().copy(bookId = "foreign", uriString = "file:///data/user/0/io.other/files/books/restored%20book.epub"),
                book().copy(bookId = "invalid", uriString = "file:///data/user/11/io.example.reader/files/books/../other.epub"),
                book().copy(bookId = "host", uriString = "file://host/data/user/11/io.example.reader/files/books/late.epub")
            )
            books.insertOrUpdateFiles(untouched + listOf(moved, late))
            AndroidBackupRestoreCoordinator.reconcileDatabase(db, files)
            assertEquals(late.copy(isAvailable = false), books.getFileByBookId("late"))
            val arrived = original.resolveSibling("late.epub").apply { writeText("later") }
            repeat(2) {
                AndroidBackupRestoreCoordinator.reconcileDatabase(db, files)
                assertEquals(moved.copy(uriString = Uri.fromFile(original).toString()), books.getFileByBookId(moved.bookId))
                assertEquals(late.copy(uriString = Uri.fromFile(arrived).toString()), books.getFileByBookId("late"))
                untouched.forEach { assertEquals(it, books.getFileByBookId(it.bookId)) }
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `database restore keeps unmirrored progress and shelf links until private bytes return`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val root = kotlin.io.path.createTempDirectory("library-restore").toFile()
        val files = root.resolve("io.example.reader/files")
        val original = files.resolve("books/One.epub")
        val snapshot = "${root.name}-source.db"
        val restored = "${root.name}-restored.db"
        // Use a closed, self-contained database so copying the fixture needs no live WAL.
        suspend fun open(name: String, block: suspend (AppDatabase) -> Unit) {
            val library = AppDatabase.libraryBuilder(context, name)
                .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                .allowMainThreadQueries().build()
            try {
                block(library)
            } finally {
                library.close()
            }
        }

        val bytes = "original book bytes".toByteArray()
        val row = book().copy(
            uriString = "file:///data/user/11/io.example.reader/files/books/One.epub",
            fileSize = bytes.size.toLong(), customName = "My title",
            bookmarks = """[{"cfi":"/2","chapterTitle":"One","snippet":"Harbor"}]""",
            highlights = """[{"id":"note","cfi":"/2","chapterIndex":0,"note":"Keep this"}]""",
            lastPositionCfi = "/2", readingPositionModifiedTimestamp = 1_000L,
        )
        val pending = progressEntity(4, "/4/2:7", 55f, 5_000L).copy(locatorBlockIndex = 2, locatorCharOffset = 7)
        val shelf = ShelfEntity("s", "Keep", createdAt = 100L, updatedAt = 101L)
        val links = listOf(BookShelfCrossRef(row.bookId, shelf.id, 102L))
        try {
            open(snapshot) { source ->
                source.recentFileDao().insertOrUpdateFile(row)
                source.shelfDao().insertShelf(shelf)
                source.shelfDao().insertBookShelfCrossRefs(links)
                // Simulate process exit after a page turn, before the reader closes.
                source.readingProgressDao().upsert(pending)
            }
            context.getDatabasePath(snapshot).copyTo(context.getDatabasePath(restored))

            val expected = row.copy(
                lastChapterIndex = 4, lastPositionCfi = "/4/2:7", progressPercentage = 55f,
                locatorBlockIndex = 2, locatorCharOffset = 7, readingPositionModifiedTimestamp = 5_000L,
            )
            suspend fun checkLaunch(expectedRow: RecentFileEntity) = open(restored) { library ->
                AndroidBackupRestoreCoordinator.reconcileDatabase(library, files)
                assertEquals(listOf(expectedRow), library.recentFileDao().getAllFiles())
                assertEquals(pending, library.readingProgressDao().getByBookId(row.bookId))
                assertEquals(shelf, library.shelfDao().getShelfById(shelf.id))
                assertEquals(links, library.shelfDao().getCrossRefsForShelf(shelf.id))
            }

            checkLaunch(expected.copy(isAvailable = false))
            original.parentFile!!.mkdirs()
            original.writeBytes(bytes)
            repeat(2) {
                checkLaunch(expected.copy(uriString = Uri.fromFile(original).toString()))
                assertArrayEquals(bytes, original.readBytes())
            }
        } finally {
            context.deleteDatabase(snapshot)
            context.deleteDatabase(restored)
            root.deleteRecursively()
        }
    }

    @Test
    fun `a stale backup scan cannot disable or relink a replaced book`() = runTest {
        books.insertOrUpdateFile(book())
        val row = books.getBooksForRepair().single()
        val replacement = book().copy(uriString = "content://provider/replacement")
        books.insertOrUpdateFile(replacement)
        for (uri in listOf(null, "file:///old/reflow.html")) {
            assertEquals(0, books.repairAvailability(
                row.bookId, row.uriString, row.isAvailable, row.lastModifiedTimestamp, uri, 4000L
            ))
        }
        assertEquals(replacement, books.getFileByBookId(row.bookId))
    }

    @Test
    fun `verified redownload reattaches a missing backup original only to the observed row`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val repository = RecentFilesRepository(context, db)
        val dir = context.filesDir.resolve("books").apply { mkdirs() }
        val replacement = kotlin.io.path.createTempFile(dir.toPath(), "new-", ".epub").toFile()
        val missing = replacement.resolveSibling("lost-" + replacement.name)
        try {
            replacement.writeText("original")
            val replacementUri = Uri.fromFile(replacement)
            val row = book().copy(uriString = Uri.fromFile(missing).toString(), lastPositionCfi = "/2/4:9",
                progressPercentage = 78f, bookmarks = "[{}]", customName = "Keep this", highlights = "[{}]")
            books.insertOrUpdateFile(row)
            AndroidBackupRestoreCoordinator.reconcileDatabase(db, context.filesDir)
            val backup = row.copy(isAvailable = false)
            val observed = backup.toRecentFileItem()
            assertEquals(backup, books.getFileByBookId(row.bookId))
            assertEquals(0, books.restoreDownload(row.bookId, replacementUri.toString()))
            missing.writeText("came back")
            check(!repository.restoreMissingOriginal(observed, replacementUri))
            check(missing.delete())
            for (changed in listOf(
                backup.copy(uriString = "content://provider/other"), backup.copy(isDeleted = true),
                backup.copy(sourceFolderUri = "content://provider/folder"), backup.copy(type = FileType.PDF),
                backup.copy(lastModifiedTimestamp = 2_000L), backup.copy(isAvailable = true)
            )) {
                books.insertOrUpdateFile(changed)
                check(!repository.restoreMissingOriginal(observed, replacementUri))
                check(!repository.restoreMissingOriginal(changed.toRecentFileItem(), Uri.parse("content://provider/new")))
                assertEquals(changed, books.getFileByBookId(row.bookId))
            }
            books.insertOrUpdateFile(backup)
            check(repository.restoreMissingOriginal(observed, replacementUri))
            check(!repository.restoreMissingOriginal(observed, replacementUri))
            assertEquals(row.copy(uriString = replacementUri.toString()), books.getFileByBookId(row.bookId))
        } finally {
            missing.delete()
            replacement.delete()
        }
    }

    @Test
    fun `populated v42 upgrades and unknown schemas never reset bookmarks`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val name = "bookmark-upgrade-test.db"
        suspend fun withLibrary(action: suspend (AppDatabase) -> Unit) {
            val library = AppDatabase.libraryBuilder(context, name).allowMainThreadQueries().build()
            try {
                action(library)
            } finally {
                library.close()
            }
        }
        val marker = EpubBookmark("outer", "Test", snippet = "Harbor", pageInChapter = null,
            totalPagesInChapter = null, chapterIndex = 2)
        val json = EpubAnnotationSerializer.bookmarksToJson(listOf(marker))
        try {
            withLibrary { library ->
                library.recentFileDao().insertOrUpdateFile(book().copy(bookmarks = json, lastChapterIndex = 2))
                // Schema 43 added only the progress projection.
                library.openHelper.writableDatabase.apply {
                    execSQL("DROP TABLE reading_progress")
                    version = 42
                }
            }
            withLibrary { library ->
                val row = checkNotNull(library.recentFileDao().getFileByBookId("book-1"))
                assertEquals(json, row.bookmarks)
                assertEquals("Harbor", EpubAnnotationSerializer.parseBookmarksJson(row.bookmarks).single().snippet)
                library.openHelper.writableDatabase.version = 999
            }
            val failure = runCatching { withLibrary { it.openHelper.writableDatabase } }.exceptionOrNull()
            check(failure is IllegalStateException) { "Expected a missing migration, got $failure" }
            android.database.sqlite.SQLiteDatabase.openDatabase(context.getDatabasePath(name).path,
                null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY).use { raw ->
                assertEquals(999, raw.version)
                raw.rawQuery("SELECT bookmarks FROM recent_files WHERE bookId = 'book-1'", null).use {
                    check(it.moveToFirst())
                    assertEquals(json, it.getString(0))
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun `reimport verifies copied bytes before restoring a private original and never resets the row`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val repository = RecentFilesRepository(context, db)
        val importer = io.github.fpqc.doxa.BookImporter(context)
        val source = kotlin.io.path.createTempFile("backup-source", ".epub").toFile()
        val dir = context.filesDir.resolve("books")
        val before = dir.listFiles().orEmpty().toSet()
        var recoveredCopy: java.io.File? = null
        try {
            source.writeText("original")
            val id = checkNotNull(io.github.fpqc.doxa.FileHasher.calculateSha256 { source.inputStream() })
            val saved = book().copy(bookId = id, uriString = Uri.fromFile(dir.resolve("missing.epub")).toString(),
                progressPercentage = 79f, bookmarks = "[{}]", customName = "Saved title", isAvailable = false)
            books.insertOrUpdateFile(saved)
            suspend fun recover(item: RecentFileEntity, type: FileType = FileType.EPUB) =
                importer.restoreOriginal(item.toRecentFileItem(), Uri.fromFile(source), type, repository)

            assertNull(recover(saved.copy(isDeleted = true)))
            assertNull(recover(saved.copy(sourceFolderUri = "content://provider/folder")))
            assertNull(recover(saved.copy(uriString = "content://provider/document")))
            assertNull(recover(saved.copy(uriString = null)))
            check(runCatching { recover(saved, FileType.CBZ) }.exceptionOrNull() is io.github.fpqc.doxa.OriginalImportFailed)
            source.writeText("provider changed")
            check(runCatching { recover(saved) }.exceptionOrNull() is io.github.fpqc.doxa.OriginalImportFailed)
            assertEquals(before, dir.listFiles().orEmpty().toSet())
            assertEquals(saved, books.getFileByBookId(id))

            source.writeText("original")
            val restored = checkNotNull(recover(saved))
            val expected = saved.copy(uriString = restored.uriString, isAvailable = true)
            assertEquals(expected, books.getFileByBookId(id))
            val copy = java.io.File(checkNotNull(Uri.parse(restored.uriString!!).path))
            check(copy.parentFile == dir && copy !in before)
            recoveredCopy = copy
            assertEquals("original", copy.readText())
            assertNull(recover(expected))
            assertEquals(1, dir.listFiles().orEmpty().size - before.size)
        } finally {
            source.delete()
            recoveredCopy?.delete()
        }
    }

    @Test
    fun `upsert replaces only the progress row`() = runTest {
        books.insertOrUpdateFile(book())
        val first = progressEntity(chapter = 1, cfi = "/1/0:0", percent = 10f, timestamp = 1_000L)
        progress.upsert(first)

        progress.upsert(first.copy(lastChapterIndex = 2, lastPositionCfi = "/2/5:9", progressPercentage = 25f, readingPositionModifiedTimestamp = 2_000L))

        val saved = progress.getByBookId("book-1")!!
        assertEquals(2, saved.lastChapterIndex)
        assertEquals("/2/5:9", saved.lastPositionCfi)
        assertEquals(25f, saved.progressPercentage)
        assertEquals(2_000L, saved.readingPositionModifiedTimestamp)
        assertNull(books.getFileByBookId("book-1")!!.lastPositionCfi)
    }

    @Test
    fun `newer progress rows are mirrored once without touching clean rows`() = runTest {
        books.insertOrUpdateFile(book())
        progress.upsert(
            progressEntity(chapter = 4, cfi = "/4/2:7", percent = 55f, timestamp = 5_000L)
        )

        assertEquals(1, books.mirrorNewerReadingProgress())
        val mirrored = books.getFileByBookId("book-1")!!
        assertEquals(4, mirrored.lastChapterIndex)
        assertEquals("/4/2:7", mirrored.lastPositionCfi)
        assertEquals(5_000L, mirrored.readingPositionModifiedTimestamp)

        // Both rows now agree, so the next launch must not rewrite the library row.
        assertEquals(0, books.mirrorNewerReadingProgress())
    }

    @Test
    fun cloudRetirementKeepsAnOriginalRestoredDuringConfirmation() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val repository = RecentFilesRepository(context, db)
        val dir = context.filesDir.resolve("books").apply { mkdirs() }
        val file = kotlin.io.path.createTempFile(dir.toPath(), "restored-", ".epub").toFile()
        val missing = file.resolveSibling("missing-" + file.name)
        try {
            file.writeText("restored")
            val before = book().copy(
                uriString = Uri.fromFile(missing).toString(), isAvailable = false, bookmarks = "saved",
            )
            books.insertOrUpdateFile(before)
            val observed = requireNotNull(repository.getFileByBookId(before.bookId))
            val position = progressEntity(2, "/4/2", 52f, 3_000L)
            progress.upsert(position)
            check(repository.restoreMissingOriginal(observed, Uri.fromFile(file)))
            check(!repository.retireCloudRow(observed))
            assertEquals(
                before.copy(uriString = Uri.fromFile(file).toString(), isAvailable = true),
                books.getFileByBookId(before.bookId),
            )
            assertEquals("restored", file.readText())
            assertEquals(position, progress.getByBookId(before.bookId))
        } finally {
            file.delete()
        }
    }

    @Test
    fun cloudRetirementRequiresTheReviewedDetachedRow() = runTest {
        val repository = RecentFilesRepository(RuntimeEnvironment.getApplication(), db)
        val original = book()
        books.insertOrUpdateFile(original)
        val observed = requireNotNull(repository.getFileByBookId(original.bookId))
        check(!repository.retireCloudRow(observed))
        check(repository.detachDownload(original.bookId, requireNotNull(original.uriString)))
        val expected = observed.copy(isAvailable = false, uriString = null)
        check(!repository.retireCloudRow(expected.copy(lastModifiedTimestamp = 0L)))
        check(repository.retireCloudRow(expected))
        assertNull(books.getFileByBookId(original.bookId))
        check(!repository.retireCloudRow(expected))
    }

    @Test
    fun delayedCleanupCannotEraseHighlightsFromAReimport() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val repository = RecentFilesRepository(context, db)
        val retired = book()
        books.insertOrUpdateFile(retired)
        books.deleteFilePermanently(listOf(retired.bookId))
        books.insertOrUpdateFile(retired)
        val highlights = io.github.fpqc.doxa.pdf.data.PdfHighlightRepository(context)
            .getFileForSync(retired.bookId)
        try {
            highlights.writeText("new highlights")
            repository.cleanRetiredArtifacts(retired)
            assertEquals("new highlights", highlights.readText())
            books.deleteFilePermanently(listOf(retired.bookId))
            repository.cleanRetiredArtifacts(retired)
            check(!highlights.exists())
        } finally {
            highlights.delete()
        }
    }

    @Test
    fun `deleting a book cascades to its progress row`() = runTest {
        books.insertOrUpdateFile(book())
        progress.upsert(progressEntity(chapter = 3, cfi = "/3/0:0", percent = 40f, timestamp = 3_000L))

        books.deleteFilePermanently(listOf("book-1"))

        assertNull(progress.getByBookId("book-1"))
    }

    @Test
    fun externalCleanupRejectsEqualContentAtAnotherLocationAndKeepsProgress() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val repository = RecentFilesRepository(context, db)
        val dir = context.filesDir.resolve("books").apply { mkdirs() }
        val copy = kotlin.io.path.createTempFile(dir.toPath(), "external-", ".epub").toFile()
        val original = kotlin.io.path.createTempFile(dir.toPath(), "original-", ".epub").toFile()
        try {
            copy.writeText("same bytes")
            original.writeText("same bytes")
            val row = book().copy(uriString = Uri.fromFile(original).toString())
            books.insertOrUpdateFile(row)
            val position = progressEntity(2, "/4/2", 52f, 3_000L)
            progress.upsert(position)
            check(!repository.retireExternalCopy(row.bookId, Uri.fromFile(copy).toString()))
            assertEquals(row, books.getFileByBookId(row.bookId))
            assertEquals(position, progress.getByBookId(row.bookId))
            assertEquals("same bytes", original.readText())
            assertEquals("same bytes", copy.readText())
            check(!repository.retireExternalCopy("other", row.uriString!!))
            assertEquals("same bytes", original.readText())
            check(!repository.retireExternalCopy(row.bookId, "content://provider/books/original.epub"))
        } finally {
            copy.delete()
            original.delete()
        }
    }

    @Test
    fun externalCleanupOnlyRetiresTheRecordedPrivateCopyAndCanReplayAfterCrash() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val repository = RecentFilesRepository(context, db)
        val dir = context.filesDir.resolve("books").apply { mkdirs() }
        val copy = kotlin.io.path.createTempFile(dir.toPath(), "external-", ".epub").toFile()
        val uri = Uri.fromFile(copy).toString()
        val item = book().copy(uriString = uri)
        try {
            books.insertOrUpdateFile(item.copy(sourceFolderUri = "folder"))
            check(!repository.retireExternalCopy(item.bookId, uri))
            check(copy.exists())
            books.insertOrUpdateFile(item)
            check(repository.retireExternalCopy(item.bookId, uri))
            assertNull(books.getFileByBookId(item.bookId))
            check(!copy.exists())
            check(repository.retireExternalCopy(item.bookId, uri))
        } finally {
            copy.delete()
        }
    }

    @Test
    fun restartAfterRowDeletionUnlinksOnlyTheUnclaimedCopy() = runTest {
        val app = RuntimeEnvironment.getApplication()
        val name = "external-replay-" + System.nanoTime()
        val prefs = app.getSharedPreferences(name, android.content.Context.MODE_PRIVATE)
        val dir = app.filesDir.resolve("books").apply { mkdirs() }
        fun file(suffix: String) = dir.resolve("$name-$suffix.epub").apply { writeText("same bytes") }
        val retired = file("retired")
        val kept = file("kept")
        val orphan = file("orphan").apply { writeText("other bytes") }
        val original = book().copy(uriString = Uri.fromFile(kept).toString())
        val old = original.copy(uriString = Uri.fromFile(retired).toString())
        val other = book().copy(bookId = "other", uriString = Uri.fromFile(orphan).toString())
        val position = progressEntity(2, "/4/2", 52f, 3_000L)
        fun open() = Room.databaseBuilder(app, AppDatabase::class.java, name).build()
        fun journal(scope: CoroutineScope, database: AppDatabase) = ExternalDocuments(
            scope, prefs, MutableStateFlow(ReaderScreenState()), RecentFilesRepository(app, database),
            mockk(relaxUnitFun = true), mockk(relaxUnitFun = true),
        )
        try {
            check(prefs.edit().putString("external_file_behavior", "DELETE").commit())
            val before = open()
            try {
                val files = journal(this, before)
                val dao = before.recentFileDao()
                for (row in listOf(old, other)) {
                    dao.insertOrUpdateFile(row)
                    files.imported(row.bookId, requireNotNull(row.uriString), Job().apply { complete() })
                    // Simulate a crash after the Room transaction but before unlink and journal removal.
                    dao.deleteFilePermanently(listOf(row.bookId))
                }
                // Another import has already claimed the same content at a new private URI.
                dao.insertOrUpdateFile(original)
                before.readingProgressDao().upsert(position)
            } finally {
                before.close()
            }

            val after = open()
            try {
                coroutineScope {
                    val files = journal(this, after)
                    assertEquals(2, files.pending().size)
                    files.recover()
                }
                // DELETE applies to new imports only, never existing rows or direct temporary views.
                coroutineScope {
                    val files = journal(this, after)
                    val uri = requireNotNull(original.uriString)
                    check(!files.close(original.bookId, uri))
                    check(files.close(files.temporary(), uri))
                    check(files.pending().isEmpty())
                }
                assertEquals(original, after.recentFileDao().getFileByBookId(original.bookId))
                assertEquals(position, after.readingProgressDao().getByBookId(original.bookId))
                assertEquals("same bytes", kept.readText())
                assertEquals("same bytes", retired.readText())
                check(!orphan.exists())
            } finally {
                after.close()
            }
        } finally {
            app.deleteDatabase(name)
            app.deleteSharedPreferences(name)
            listOf(kept, retired, orphan).forEach { it.delete() }
        }
    }

    private fun progressEntity(
        chapter: Int,
        cfi: String,
        percent: Float,
        timestamp: Long,
    ) = ReadingProgressEntity(
        bookId = "book-1",
        lastChapterIndex = chapter,
        lastPositionCfi = cfi,
        progressPercentage = percent,
        locatorBlockIndex = 0,
        locatorCharOffset = 0,
        readingPositionModifiedTimestamp = timestamp,
    )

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
