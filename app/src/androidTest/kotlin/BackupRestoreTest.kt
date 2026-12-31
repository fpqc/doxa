package io.github.fpqc.doxa

import android.content.Context
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.data.AndroidBackupRestoreCoordinator
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.RecentFileEntity
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** Exercise both restore outcomes without replacing the installed library or its preferences. */
class BackupRestoreTest {
    @Test fun cloudRestoreKeepsReadingDataWithoutPrivateOriginal() = restore(transferred = false)

    @Test fun deviceTransferRebindsOriginalAfterAndroidUserChange() = restore(transferred = true)

    private fun restore(transferred: Boolean) = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val sample = BackupSample(app)
        val id = "restore-${UUID.randomUUID()}"
        val dir = File(app.cacheDir, id)
        val files = File(dir, "${app.packageName}/files")
        val source = "$id-source.db"
        val restored = "$id-restored.db"
        try {
            check(files.mkdirs())
            sample.seed(source)
            // Copy the closed database just as a restore to a different account would.
            app.getDatabasePath(source).copyTo(app.getDatabasePath(restored))
            if (transferred) {
                val original = File(files, "books/fixture.epub")
                check(original.parentFile!!.mkdirs())
                original.writeBytes(sample.bytes)
            }
            sample.verify(restored, files, transferred)
        } finally {
            app.deleteDatabase(source)
            app.deleteDatabase(restored)
            dir.deleteRecursively()
        }
    }
}

/** Use only in an isolated database. A transfer may change Android user numbers. */
internal class BackupSample(private val app: Context) {
    val bytes = "Doxa restore fixture".repeat(509).toByteArray()
    private val bookmark = """[{"cfi":"/6","chapterTitle":"Chapter 2","snippet":"Opening"}]"""
    private val epub = RecentFileEntity(
        bookId = "epub", uriString = "file:///data/user/12345/${app.packageName}/files/books/fixture.epub",
        type = FileType.EPUB, displayName = "One.epub", timestamp = 1000L, coverImagePath = null,
        title = "One", author = "Author", lastChapterIndex = 4, lastPage = null, lastPositionCfi = "/4/8:5",
        progressPercentage = 20f, isRecent = true, isAvailable = true, lastModifiedTimestamp = 1000L,
        isDeleted = false, locatorBlockIndex = 3, locatorCharOffset = 5, bookmarks = bookmark,
        sourceFolderUri = null, isReflowPreferred = false, customName = null,
        highlights = """[{"id":"H","note":"Keep this note"}]""", fileSize = bytes.size.toLong(),
        seriesName = null, seriesIndex = null, description = null,
        folderTextMetadataParsed = false, readingPositionModifiedTimestamp = 900L,
    )

    suspend fun seed(name: String) {
        check(!app.getDatabasePath(name).exists())
        val db = AppDatabase.libraryBuilder(app, name).build()
        try {
            db.recentFileDao().insertOrUpdateFiles(listOf(epub))
            with(db.openHelper.writableDatabase) {
                execSQL("INSERT INTO shelves VALUES ('s','Shelf',0,NULL,100,101,0)")
                execSQL("INSERT INTO book_shelf_cross_ref VALUES ('epub','s',100)")
                execSQL(
                    "INSERT INTO reading_progress(bookId,lastChapterIndex,lastPositionCfi,progressPercentage," +
                        "locatorBlockIndex,locatorCharOffset,readingPositionModifiedTimestamp) " +
                        "VALUES ('epub',8,'/4/10:7',42,9,7,5000)",
                )
            }
        } finally {
            db.close()
        }
    }

    suspend fun verify(name: String, files: File, transferred: Boolean) {
        check(app.getDatabasePath(name).isFile)
        val original = File(files, "books/fixture.epub")
        val db = AppDatabase.libraryBuilder(app, name).build()
        try {
            repeat(2) {
                AndroidBackupRestoreCoordinator.reconcileDatabase(db, files)
                val row = requireNotNull(db.recentFileDao().getFileByBookId("epub"))
                check(row.isAvailable == transferred)
                if (transferred) {
                    check(row.uriString == Uri.fromFile(original).toString())
                    check(original.readBytes().contentEquals(bytes))
                } else {
                    check(!original.exists() && row.uriString == epub.uriString)
                }
                check(row.progressPercentage == 42f && row.lastPositionCfi == "/4/10:7")
                check(row.bookmarks == epub.bookmarks && row.highlights == epub.highlights)
                check(db.shelfDao().getCrossRefsForShelf("s").single().bookId == "epub")
            }
        } finally {
            db.close()
        }
    }
}
