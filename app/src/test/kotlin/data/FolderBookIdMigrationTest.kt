package io.github.fpqc.doxa.data

import androidx.room.Room
import android.content.Context
import android.net.Uri
import io.github.fpqc.doxa.BOOK_REPLACEMENTS_KEY
import io.github.fpqc.doxa.TTS_REPLACEMENTS_KEY
import io.github.fpqc.doxa.epubreader.FORMAT_IS_LOCAL_PREFIX
import io.github.fpqc.doxa.epubreader.SETTINGS_PREFS_NAME
import io.github.fpqc.doxa.epubreader.StyleField
import io.github.fpqc.doxa.epubreader.THEME_IS_LOCAL_PREFIX
import io.github.fpqc.doxa.loadBookReplacementPreferences
import io.github.fpqc.doxa.loadTtsReplacementPreferences
import io.github.fpqc.doxa.canMigrateFolderSidecars
import io.github.fpqc.doxa.confirmsCopy
import io.github.fpqc.doxa.shared.LOCAL_FOLDER_SYNC_DATA_DIR
import io.github.fpqc.doxa.shared.localFolderSyncAnnotationFileName
import io.github.fpqc.doxa.audiobook.BookTtsListeningProgressEntity
import io.github.fpqc.doxa.mediaoverlay.MediaOverlayNarrationProgressEntity
import io.github.fpqc.doxa.pdf.data.PdfAnnotationRepository
import kotlinx.coroutines.flow.first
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

@RunWith(RobolectricTestRunner::class)
class FolderBookIdMigrationTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var db: AppDatabase
    private lateinit var repository: RecentFilesRepository
    private val files get() = db.recentFileDao()
    private fun annotation(id: String) = PdfAnnotationRepository(context).getAnnotationFilePath(id)

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        repository = RecentFilesRepository(context, db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun migratesMembershipsReadingStateAndPendingExportsWithoutOpeningTheBook() = runTest {
        val row = entity("old", 0)
        files.insertOrUpdateFile(row)
        val shelf = BookShelfCrossRef("old", "s", 19)
        val tag = BookTagCrossRef("old", "t")
        val progress = ReadingProgressEntity("old", locatorCharOffset = 98)
        val speech = BookTtsListeningProgressEntity("old", sourceOffset = 151)
        val narration = MediaOverlayNarrationProgressEntity("old", 1, 2, 3, 4)
        val pending = PendingFolderAnnotationExportEntity("old", 2, 3, 4, reason = "test")
        db.shelfDao().insertShelf(ShelfEntity("s", "Books", createdAt = 1, updatedAt = 1))
        db.shelfDao().insertBookShelfCrossRefs(listOf(shelf))
        db.tagDao().insertTag(TagEntity("t", "Best", null, 1))
        db.tagDao().insertBookTagCrossRefs(listOf(tag))
        db.readingProgressDao().upsert(progress)
        db.bookTtsListeningProgressDao().upsert(speech)
        db.mediaOverlayNarrationProgressDao().upsert(narration)
        db.pendingFolderAnnotationExportDao().put(pending)
        annotation("old").writeText("[]")
        repository.migrateBookIdLocally("old", "new")
        repository.migrateBookIdLocally("old", "new")
        repository.migrateBookIdLocally("new", "new")
        assertNull(files.getFileByBookId("old"))
        assertEquals(row.copy(bookId = "new"), files.getFileByBookId("new"))
        assertEquals(1, files.detachDownload("new", row.uriString!!))
        assertEquals(1, files.restoreDownload("new", row.uriString!!))
        assertEquals(shelf.copy(bookId = "new"), db.shelfDao().getCrossRefsForShelf("s").single())
        assertEquals(tag.copy(bookId = "new"), db.tagDao().getAllBookTagCrossRefs().first().single())
        assertEquals(progress.copy(bookId = "new"), db.readingProgressDao().getByBookId("new"))
        assertEquals(speech.copy(bookId = "new"), db.bookTtsListeningProgressDao().get("new"))
        assertEquals(narration.copy(bookId = "new"), db.mediaOverlayNarrationProgressDao().get("new"))
        assertEquals(pending.copy(bookId = "new"), db.pendingFolderAnnotationExportDao().getAll().single())
        assertEquals("[]", annotation("new").readText())
        assertFalse(annotation("old").exists())
    }

    @Test
    fun restoredStylesAndReplacementRulesFollowARekeyWithoutLeakingToTheNextBook() = runTest {
        files.insertOrUpdateFile(entity("old", 0))
        val styles = context.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
        val rules = context.getSharedPreferences("reader_prefs", Context.MODE_PRIVATE)
        val size = StyleField.Size.prefix
        val weight = StyleField.Weight.prefix
        val theme = StyleField.Theme.prefix
        styles.edit().putFloat(size + "old", 23f).putInt(weight + "old", 500)
            .putString(theme + "old", "dark").putBoolean(THEME_IS_LOCAL_PREFIX + "old", true)
            .putBoolean(FORMAT_IS_LOCAL_PREFIX + "old", false)
            .putFloat(size + "sibling-old", 17f).putFloat(StyleField.Size.overrideKey, 19f).apply()
        val rule = """[{"id":"r1","from":"a","to":"b","future":42}]"""
        rules.edit()
            .putString(BOOK_REPLACEMENTS_KEY,
                """{"fileRules":{"old":$rule,"other":$rule},"disabledLocalBooks":["old"],"globalRules":[]}""")
            .putString(TTS_REPLACEMENTS_KEY,
                """{"bookRules":{"old":$rule},"bookSettings":{"old":{"localRulesEnabled":false}}}""")
            .apply()
        // Simulate process death after copying the preferences but before the Room commit.
        copyFolderBookPreferences(context, "old", "new", retireSource = false)
        assertTrue(styles.contains(size + "old"))
        repository.migrateBookIdLocally("old", "new")
        files.insertOrUpdateFile(entity("old", 1))
        assertFalse(styles.contains(size + "old"))
        assertFalse(styles.contains(FORMAT_IS_LOCAL_PREFIX + "old"))
        assertEquals(23f, styles.all[size + "new"])
        assertEquals(500, styles.all[weight + "new"])
        assertEquals("dark", styles.all[theme + "new"])
        assertEquals(true, styles.all[THEME_IS_LOCAL_PREFIX + "new"])
        assertEquals(false, styles.all[FORMAT_IS_LOCAL_PREFIX + "new"])
        assertEquals(17f, styles.all[size + "sibling-old"])
        assertEquals(19f, styles.all[StyleField.Size.overrideKey])
        val words = loadBookReplacementPreferences(context)
        assertEquals(setOf("new", "other"), words.fileRules.keys)
        assertEquals(setOf("new"), words.disabledLocalBooks)
        assertEquals("r1", words.rulesForFile("new").single().id)
        val speech = loadTtsReplacementPreferences(context)
        assertEquals(setOf("new"), speech.bookRules.keys)
        assertEquals(setOf("new"), speech.bookSettings.keys)
        assertFalse(speech.settingsForBook("new").localRulesEnabled)
        assertTrue(rules.getString(TTS_REPLACEMENTS_KEY, null)!!.contains("future"))
    }

    @Test
    fun conflictingRestoredPreferencesLeaveBothIdentitiesAndRoomIntact() = runTest {
        files.insertOrUpdateFile(entity("old", 0))
        val styles = context.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
        val rules = context.getSharedPreferences("reader_prefs", Context.MODE_PRIVATE)
        val size = StyleField.Size.prefix
        styles.edit().putFloat(size + "old", 21f).apply()
        val original = """{"bookRules":{"old":[{"id":"a"}],"new":[{"id":"b"}]}}"""
        rules.edit().putString(TTS_REPLACEMENTS_KEY, original).apply()
        assertTrue(runCatching { repository.migrateBookIdLocally("old", "new") }.exceptionOrNull() is IllegalStateException)
        assertEquals(original, rules.getString(TTS_REPLACEMENTS_KEY, null))
        assertFalse(styles.contains(size + "new"))
        rules.edit().remove(TTS_REPLACEMENTS_KEY).apply()
        styles.edit().putFloat(size + "new", 24f).apply()
        assertTrue(runCatching { repository.migrateBookIdLocally("old", "new") }.exceptionOrNull() is IllegalStateException)
        assertEquals(21f, styles.all[size + "old"])
        assertEquals(24f, styles.all[size + "new"])
        assertEquals(entity("old", 0), files.getFileByBookId("old"))
        assertNull(files.getFileByBookId("new"))
    }

    @Test
    fun existingDestinationBookPreventsMovingFilesOrReplacingEitherRow() = runTest {
        files.insertOrUpdateFiles(listOf(entity("old", 0), entity("new", 1)))
        annotation("old").writeText("[]")
        assertTrue(runCatching { repository.migrateBookIdLocally("old", "new") }.exceptionOrNull() is IllegalStateException)
        assertEquals(entity("old", 0), files.getFileByBookId("old"))
        assertEquals(entity("new", 1), files.getFileByBookId("new"))
        assertEquals("[]", annotation("old").readText())
        assertFalse(annotation("new").exists())
    }

    @Test
    fun conflictingAnnotationsRollBackRowsAndAllowRetryOnlyWithAnIdenticalCopy() = runTest {
        files.insertOrUpdateFile(entity("old", 0))
        val progress = ReadingProgressEntity("old", locatorCharOffset = 12)
        db.readingProgressDao().upsert(progress)
        annotation("old").writeText("[1]")
        annotation("new").writeText("[2]")
        assertTrue(runCatching { repository.migrateBookIdLocally("old", "new") }.exceptionOrNull() is IllegalStateException)
        assertNull(files.getFileByBookId("new"))
        assertEquals(progress, db.readingProgressDao().getByBookId("old"))
        assertEquals("[1]", annotation("old").readText())
        assertEquals("[2]", annotation("new").readText())
        annotation("new").writeText("[1]")
        repository.migrateBookIdLocally("old", "new")
        assertEquals("[1]", annotation("new").readText())
        assertEquals(progress.copy(bookId = "new"), db.readingProgressDao().getByBookId("new"))
    }

    @Test
    fun aSuccessfulSaveStillRequiresMatchingSourceAndDestinationBeforeRetirement() {
        val root = context.cacheDir.resolve("migration-read-back")
        val dir = root.resolve(LOCAL_FOLDER_SYNC_DATA_DIR).also { it.mkdirs() }
        fun read() = LocalSyncUtils.readMigrationSidecars(context, Uri.EMPTY, root, setOf("old", "new"))
        fun write(id: String, text: String) = dir.resolve(localFolderSyncAnnotationFileName(id))
            .writeText("""{"bookId":"$id","timestamp":5,"data":{"note":"$text"}}""")
        write("old", "first")
        val original = read().annotations.getValue("old")
        assertFalse(read().confirmsCopy("old", "new", null, original))
        write("new", "first")
        assertTrue(read().confirmsCopy("old", "new", null, original))
        write("new", "other")
        assertFalse(read().confirmsCopy("old", "new", null, original))
        write("old", "other")
        assertFalse(read().confirmsCopy("old", "new", null, original))
    }

    @Test
    fun linkedFolderMigrationRejectsUnreadableDuplicateOrConflictingBackups() {
        val root = context.cacheDir.resolve("migration-fixture")
        val dir = root.resolve(LOCAL_FOLDER_SYNC_DATA_DIR).also { it.mkdirs() }
        fun read() = LocalSyncUtils.readMigrationSidecars(context, Uri.EMPTY, root, setOf("old", "new"))
        val source = dir.resolve(localFolderSyncAnnotationFileName("old"))
        source.writeText("invalid")
        assertTrue(runCatching { read() }.isFailure)
        source.writeText("""{"bookId":"old","timestamp":3,"data":{"note":"old"}}""")
        val old = read().annotations.getValue("old")
        val target = dir.resolve(localFolderSyncAnnotationFileName("new"))
        target.writeText("""{"bookId":"new","timestamp":3,"data":{"note":"different"}}""")
        assertFalse(canMigrateFolderSidecars(null, null, old, read().annotations["new"]))
        assertTrue(canMigrateFolderSidecars(null, null, old, old))
        source.copyTo(dir.resolve(".old_annotations.json"))
        assertTrue(runCatching { read() }.isFailure)
        assertTrue(source.exists() && target.exists())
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