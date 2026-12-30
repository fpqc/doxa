package io.github.fpqc.doxa

import androidx.room.Room
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.RecentFileEntity
import io.github.fpqc.doxa.data.RecentFilesRepository
import io.github.fpqc.doxa.data.ShelfDao
import io.github.fpqc.doxa.data.ShelfEntity
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * `book_shelf_cross_ref.bookId` is a foreign key into `recent_files(bookId)`, so a
 * cross-ref for a book with no local row aborts the whole insert batch with
 * `SQLiteConstraintException` (787). Cloud sync reaches this because it filters shelf
 * book ids with `syncableBookIds`, which is built from local AND remote book metadata
 * and therefore admits books this device never materialised -- reliably a remote-only
 * book that is itself deleted, since the book merge skips inserting it while the shelf
 * document still lists it. See docs/crashlytics-triage.md#68.
 *
 * These run against a real Room database (not mocks) because the constraint being
 * tested is enforced by SQLite, and the store resolves its DB through the
 * `AppDatabase.getDatabase` singleton.
 */
@RunWith(RobolectricTestRunner::class)
class AndroidLibraryMutationStoreShelfTest {

    private lateinit var db: AppDatabase
    private lateinit var shelfDao: ShelfDao
    private lateinit var store: AndroidLibraryMutationStore

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        shelfDao = db.shelfDao()
        mockkObject(AppDatabase.Companion)
        every { AppDatabase.getDatabase(any()) } returns db
        store = AndroidLibraryMutationStore(RuntimeEnvironment.getApplication())
    }

    @After
    fun tearDown() {
        unmockkObject(AppDatabase.Companion)
        db.close()
    }

    @Test
    fun cloudOnlyBooksKeepTheSameShelfParentThroughDownloadAndReconnect() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val files = RecentFilesRepository(context, db)
        val catalog = MutableStateFlow(SftpCatalog())
        val mutations = AndroidLibraryMutationStore(context, catalog)
        val remote = RemoteBook("a".repeat(64), "book.epub", "Remote", null, "EPUB", 42)
        val id = "cloud-reader-hash-generation"
        val live = SftpCatalog(books = mapOf(id to remote, "unused" to remote.copy(id = "b".repeat(64))))
        catalog.value = live
        shelfDao.insertShelf(ShelfEntity("s", "Books", createdAt = 1, updatedAt = 1))
        mutations.addBooksToShelf("missing", setOf("unused"))
        mutations.addBooksToShelf("s", setOf(id, "ghost"))
        val parent = requireNotNull(files.getFileByBookId(id))
        assertEquals(listOf(id), db.recentFileDao().getAllBookIds())
        assertFalse(parent.isAvailable)
        assertFalse(parent.isRecent)
        assertTrue(parent.uriString == null)
        val link = shelfDao.getCrossRefsForShelf("s").single()
        assertEquals(id, link.bookId)
        val download = parent.copy(uriString = "file:///private/book.epub", isAvailable = true,
            dateAddedTimestamp = 17L, fileContentModifiedTimestamp = 23L, coverImagePath = "cover.jpg")
        assertTrue(files.attachCloudDownload(download))
        assertFalse(files.attachCloudDownload(download.copy(uriString = "file:///second.epub")))
        val current = requireNotNull(files.getFileByBookId(id))
        assertTrue(current.isAvailable)
        assertEquals("cover.jpg", current.coverImagePath)
        assertEquals(17L, current.dateAddedTimestamp)
        assertTrue(files.detachDownload(id, requireNotNull(download.uriString)))
        val detached = requireNotNull(files.getFileByBookId(id))
        catalog.value = SftpCatalog()
        assertTrue(catalog.value.merge(listOf(detached)).isEmpty())
        val other = SftpCatalog(books = mapOf("cloud-other" to remote))
        assertEquals("cloud-other", other.merge(listOf(detached)).single().bookId)
        catalog.value = live
        assertEquals(id, catalog.value.merge(listOf(detached)).single { it.bookId == id }.bookId)
        assertEquals(listOf(link), shelfDao.getCrossRefsForShelf("s"))
        db.recentFileDao().deleteFilePermanently(listOf(id))
        assertTrue(shelfDao.getCrossRefsForShelf("s").isEmpty())
    }

    @Test
    fun `updating an existing shelf preserves its members and add times`() = runTest {
        val shelf = ShelfEntity(id = "s", name = "Before", createdAt = 1, updatedAt = 1)
        db.recentFileDao().insertOrUpdateFile(entity("present", 0))
        shelfDao.insertShelf(shelf)
        store.addBooksToShelf("s", setOf("present"))
        val member = shelfDao.getCrossRefsForShelf("s").single()
        shelfDao.insertShelf(shelf.copy(name = "After", updatedAt = 2))
        assertEquals("After", shelfDao.getShelfById("s")!!.name)
        assertEquals(listOf(member), shelfDao.getCrossRefsForShelf("s"))
    }

    @Test
    fun `replaying legacy migration preserves newer names memberships and deletions`() = runTest {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("reader_user_prefs", 0)
        val marker = "is_shelves_migrated_to_room"
        fun legacyId(name: String) = java.util.UUID.nameUUIDFromBytes(name.toByteArray()).toString()
        val shelf = legacyId("Old")
        val deleted = legacyId("Gone")
        db.recentFileDao().insertOrUpdateFiles(listOf(entity("a", 0), entity("b", 1)))
        prefs.edit().putBoolean(marker, false).putStringSet("shelf_names", setOf("Old", "Gone"))
            .putStringSet("shelf_content_Old", setOf("a")).commit()
        store.migrateLegacyShelves()
        assertEquals("a", shelfDao.getCrossRefsForShelf(shelf).single().bookId)
        store.renameShelf(shelf, "New")
        store.removeBooksFromShelf(shelf, setOf("a"))
        store.addBooksToShelf(shelf, setOf("b"))
        store.deleteShelf(deleted)
        prefs.edit().putBoolean(marker, false).commit()
        store.migrateLegacyShelves()
        assertEquals("New", shelfDao.getShelfById(shelf)!!.name)
        assertEquals("b", shelfDao.getCrossRefsForShelf(shelf).single().bookId)
        assertTrue(shelfDao.getShelfById(deleted)!!.isDeleted)
    }

    @Test
    fun `remote shelf skips books with no local row instead of violating the foreign key`() = runTest {
        db.recentFileDao().insertOrUpdateFile(entity("present", 0))
        shelfDao.insertShelf(ShelfEntity(id = "s", name = "S", createdAt = 1L, updatedAt = 1L))

        // "ghost" is remote-only and deleted: it is in syncableBookIds but never became a
        // recent_files row. Before the fix this threw SQLiteConstraintException.
        val applied = store.applyRemoteShelf(
            shelfId = "s",
            name = "S",
            bookIds = listOf("present", "ghost"),
            timestamp = 5L,
            isDeleted = false,
        )

        assertTrue(applied)
        assertEquals(listOf("present"), shelfDao.getCrossRefsForShelf("s").map { it.bookId })
    }

    @Test
    fun `remote shelf whose every book is unknown still applies without throwing`() = runTest {
        val applied = store.applyRemoteShelf(
            shelfId = "fresh",
            name = "Fresh",
            bookIds = listOf("ghost-a", "ghost-b"),
            timestamp = 5L,
            isDeleted = false,
        )

        assertTrue(applied)
        assertTrue(shelfDao.getCrossRefsForShelf("fresh").isEmpty())
        // The shelf itself must still land; only the unusable refs are dropped.
        assertEquals("Fresh", shelfDao.getShelfById("fresh")?.name)
    }

    @Test
    fun `remote shelf keeps every book that does have a local row`() = runTest {
        db.recentFileDao().insertOrUpdateFiles(
            listOf(entity("a", 0), entity("b", 1), entity("c", 2))
        )

        store.applyRemoteShelf(
            shelfId = "full",
            name = "Full",
            bookIds = listOf("a", "b", "c"),
            timestamp = 5L,
            isDeleted = false,
        )

        assertEquals(
            setOf("a", "b", "c"),
            shelfDao.getCrossRefsForShelf("full").map { it.bookId }.toSet(),
        )
    }

    @Test
    fun `remote shelf replaces prior contents and still drops unknown books`() = runTest {
        db.recentFileDao().insertOrUpdateFiles(listOf(entity("a", 0), entity("b", 1)))
        store.applyRemoteShelf("full", "Full", listOf("a", "b"), 5L, isDeleted = false)

        store.applyRemoteShelf("full", "Full", listOf("b", "ghost"), 9L, isDeleted = false)

        assertEquals(listOf("b"), shelfDao.getCrossRefsForShelf("full").map { it.bookId })
    }

    @Test
    fun `smart shelves are not overwritten by remote application`() = runTest {
        db.recentFileDao().insertOrUpdateFile(entity("a", 0))
        shelfDao.insertShelf(
            ShelfEntity(id = "smart", name = "Smart", isSmart = true, createdAt = 1L, updatedAt = 1L)
        )

        val applied = store.applyRemoteShelf("smart", "Hijack", listOf("a"), 5L, isDeleted = false)

        assertFalse(applied)
        assertEquals("Smart", shelfDao.getShelfById("smart")?.name)
        assertTrue(shelfDao.getCrossRefsForShelf("smart").isEmpty())
    }

    @Test
    fun `deleted remote shelf applies no cross refs even for books that exist`() = runTest {
        db.recentFileDao().insertOrUpdateFile(entity("a", 0))

        store.applyRemoteShelf("gone", "Gone", listOf("a"), 5L, isDeleted = true)

        assertTrue(shelfDao.getCrossRefsForShelf("gone").isEmpty())
        assertEquals(true, shelfDao.getShelfById("gone")!!.isDeleted)
    }

    @Test
    fun `adding books to a shelf drops unknown ids instead of violating the foreign key`() = runTest {
        db.recentFileDao().insertOrUpdateFile(entity("present", 0))
        shelfDao.insertShelf(ShelfEntity(id = "s", name = "S", createdAt = 1L, updatedAt = 1L))

        store.addBooksToShelf("s", setOf("present", "ghost"))

        assertEquals(listOf("present"), shelfDao.getCrossRefsForShelf("s").map { it.bookId })
    }

    @Test
    fun `adding books to a shelf still advances the timestamp when every id is unknown`() = runTest {
        shelfDao.insertShelf(ShelfEntity(id = "s", name = "S", createdAt = 1L, updatedAt = 1L))

        store.addBooksToShelf("s", setOf("ghost"))

        assertTrue(shelfDao.getCrossRefsForShelf("s").isEmpty())
        // Dropping the refs must not skip touchShelf: the shelf is still touched so the
        // edit propagates to other devices on the next sync.
        assertTrue(shelfDao.getShelfById("s")!!.updatedAt > 1L)
    }

    @Test
    fun `tombstoned books still count as existing rows`() = runTest {
        // Soft-deleted books keep their recent_files row, so a shelf may legitimately
        // reference one. Only a row that is truly absent must be dropped.
        db.recentFileDao().insertOrUpdateFile(entity("tombstone", 0))
        db.recentFileDao().markAsDeleted(listOf("tombstone"), timestamp = 5_000L)

        store.applyRemoteShelf("t", "T", listOf("tombstone"), 5L, isDeleted = false)

        assertEquals(listOf("tombstone"), shelfDao.getCrossRefsForShelf("t").map { it.bookId })
    }

    @Test
    fun `adding books to a shelf that no longer exists is dropped instead of violating the foreign key`() = runTest {
        // `book_shelf_cross_ref` has a second foreign key, shelfId -> shelves(id). A caller
        // holding an id whose shelf row is gone (local-data reset, stale UI selection) would
        // otherwise abort the insert with the same 787 as a missing book.
        db.recentFileDao().insertOrUpdateFile(entity("present", 0))

        store.addBooksToShelf("no-such-shelf", setOf("present"))

        assertTrue(shelfDao.getCrossRefsForShelf("no-such-shelf").isEmpty())
        assertTrue(shelfDao.getShelfById("no-such-shelf") == null)
    }

    @Test
    fun `shelf cross ref writes check both foreign keys inside one write transaction`() {
        // The existence check must share a transaction with the insert, otherwise a book
        // hard-deleted by sync/folder rescan between the two (deleteFilePermanently) still
        // produces the reported 787. Behavioural interleaving is not reproducible in a unit
        // test, so this pins the structure the guarantee depends on.
        val source = sourceFile("AndroidLibraryMutationStore.kt").readText()

        val addBody = source.substringAfter("override suspend fun addBooksToShelf")
            .substringBefore("override suspend fun renameShelf")
        assertTrue(
            "addBooksToShelf must run its check and insert in one transaction",
            addBody.contains("database.withTransaction")
        )
        assertTrue(addBody.indexOf("database.withTransaction") < addBody.indexOf("insertBookShelfCrossRefs"))

        // `migrateLegacyShelves` is the last declaration in the file.
        val migrationBody = source.substringAfter("suspend fun migrateLegacyShelves")
        assertTrue(
            "migrateLegacyShelves must insert the shelf and its refs atomically",
            migrationBody.contains("database.withTransaction")
        )

        val guardBody = source.substringAfter("private suspend fun bookShelfCrossRefsForExistingBooks")
            .substringBefore("private suspend fun bookTagCrossRefsForExistingBooks")
        assertTrue(
            "both parent tables must be checked: shelf row and book rows",
            guardBody.contains("getShelfById(shelfId)") && guardBody.contains("existingLibraryBookIds()")
        )
    }

    private fun sourceFile(relativePath: String): File {
        val candidates = listOf(
            File("src/main/kotlin/$relativePath"),
            File("app/src/main/kotlin/$relativePath"),
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Source not found: $relativePath (cwd=${File(".").absolutePath})")
    }

    private fun entity(bookId: String, index: Int): RecentFileEntity =
        RecentFileEntity(
            bookId = bookId,
            uriString = "content://books/$index",
            type = io.github.fpqc.doxa.FileType.EPUB,
            displayName = "Book $index.epub",
            timestamp = 1_000L + index,
            coverImagePath = null,
            title = "Book $index",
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