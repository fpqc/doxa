package io.github.fpqc.doxa

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import io.github.fpqc.doxa.cloudlibrary.importSshIdentity
import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.RecentFileEntity
import io.github.fpqc.doxa.data.RecentFilesRepository
import io.github.fpqc.doxa.shared.AnnotationIds
import io.github.fpqc.doxa.shared.EpubAnnotationSerializer
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

/**
 * Run with upgradePhase=seed on the previous app, then verify after an in-place
 * install, passing the same fresh upgradeId UUID. An ordinary run does both.
 * All writes are to the fixture's own databases, preferences and key.
 */
class LibraryUpgradeTest {
    private val args = InstrumentationRegistry.getArguments()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val phase = args.getString("upgradePhase") ?: "both"
    private val id = UUID.fromString(args.getString("upgradeId") ?: UUID.randomUUID().toString()).toString()
    private val name = "upgrade-test-$id"
    private val preferences = app.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val isolated = object : ContextWrapper(app) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(key: String, mode: Int): SharedPreferences {
            check(key == "cloud_library_v3")
            return preferences
        }
    }
    private val profile = ConnectionState(Binding("test.invalid", 22, "fixture", "SHA256:pin", "/books", id), Mode.SFTP)
    private val bookmark = """[{"cfi":"/6","chapterTitle":"Chapter 2","snippet":"Legacy"}]"""
    private val epub = RecentFileEntity(
        bookId = "epub", uriString = "content://fixture/epub", type = FileType.EPUB,
        displayName = "One.epub", timestamp = 1000L, coverImagePath = null, title = "One",
        author = "Author", lastChapterIndex = 4, lastPage = null, lastPositionCfi = "/4/8:5",
        progressPercentage = 20f, isRecent = true, isAvailable = true, lastModifiedTimestamp = 1000L,
        isDeleted = false, locatorBlockIndex = 3, locatorCharOffset = 5, bookmarks = bookmark,
        sourceFolderUri = null, isReflowPreferred = false, customName = null,
        highlights = """[{"id":"H"}]""", fileSize = 123L, seriesName = null, seriesIndex = null,
        description = null, folderTextMetadataParsed = false, readingPositionModifiedTimestamp = 900L
    )
    private val pdf = epub.copy(bookId = "pdf", type = FileType.PDF, uriString = "content://fixture/pdf",
        displayName = "Two.pdf", lastPage = 7, lastPositionCfi = null, lastChapterIndex = null)

    private fun db(version: Int) = AppDatabase.libraryBuilder(app, "$name-$version.db").build()

    private suspend fun seed(version: Int) {
        val old = db(version)
        try {
            old.recentFileDao().insertOrUpdateFiles(listOf(epub, pdf))
            with(old.openHelper.writableDatabase) {
                execSQL("INSERT INTO shelves VALUES ('s','Shelf',0,NULL,100,101,0)")
                execSQL("INSERT INTO book_shelf_cross_ref VALUES ('epub','s',100)")
                execSQL("INSERT INTO tags VALUES ('t','Tag',NULL,100)")
                execSQL("INSERT INTO book_tag_cross_ref VALUES ('epub','t')")
                // Both APKs use schema 43. Also reconstruct the two prior schemas in separate files.
                if (version == 41) {
                    execSQL("DROP INDEX index_recent_files_isDeleted_timestamp")
                    execSQL("DROP INDEX index_recent_files_uriString")
                    execSQL("DROP INDEX index_recent_files_sourceFolderUri")
                }
                if (version < 43) execSQL("DROP TABLE reading_progress")
                this.version = version
            }
        } finally {
            old.close()
        }
    }

    private suspend fun verify(version: Int) {
        val upgraded = db(version)
        try {
            val files = upgraded.recentFileDao()
            assertEquals(epub, files.getFileByBookId("epub"))
            assertEquals(pdf, files.getFileByBookId("pdf"))
            val saved = EpubAnnotationSerializer.parseBookmarksJson(requireNotNull(files.getFileByBookId("epub")?.bookmarks))
            val rewritten = EpubAnnotationSerializer.bookmarksToJson(saved.map { it.copy(identity = AnnotationIds.create()) })
            assertEquals(1, EpubAnnotationSerializer.parseBookmarksJson(rewritten, listOf("Chapter 1", "Chapter 2")).single().chapterIndex)
            val store = RecentFilesRepository(app, upgraded)
            files.updatePdfReadingPosition("pdf", 50, 74f, 5000L)
            store.mirrorReadingProgressToRecentFiles("pdf")
            assertEquals(74f, files.getFileByBookId("pdf")?.progressPercentage)
            val sql = upgraded.openHelper.readableDatabase
            assertEquals(43, sql.version)
            for (table in listOf("book_shelf_cross_ref", "book_tag_cross_ref")) {
                sql.query("SELECT bookId FROM $table").use {
                    assertTrue(it.moveToFirst())
                    assertEquals("epub", it.getString(0))
                }
            }
            sql.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
            sql.query("PRAGMA integrity_check").use { assertTrue(it.moveToFirst()); assertEquals("ok", it.getString(0)) }
        } finally {
            upgraded.close()
        }
    }

    private suspend fun saveKey() {
        val pair = KeyPair.genKeyPair(JSch(), KeyPair.RSA, 2048)
        try {
            val passphrase = UUID.randomUUID().toString()
            val pem = ByteArrayOutputStream().also {
                pair.writePrivateKey(it, passphrase.encodeToByteArray())
            }.toByteArray()
            val identity = try { requireNotNull(importSshIdentity(pem, passphrase)) } finally { pem.fill(0) }
            CloudVault(isolated).save(profile.binding, identity)
        } finally {
            pair.dispose()
        }
    }

    @Test fun librarySurvivesUpdate() = runBlocking {
        require(phase in listOf("seed", "verify", "cleanup", "both"))
        val versions = 41..43
        if (phase == "seed" || phase == "both") {
            check(preferences.all.isEmpty() && versions.none { app.getDatabasePath("$name-$it.db").exists() })
            check(preferences.edit().putString("fixtureId", id).commit())
        }
        check(preferences.getString("fixtureId", null) == id)
        var keep = false
        try {
            if (phase == "seed" || phase == "both") {
                for (v in versions) seed(v)
                val pending = Pending(id, "a".repeat(64), AnnotationIds.next(), "epub", Work.UPLOAD, id, true)
                check(preferences.edit().putString("binding", Json.encodeToString(profile))
                    .putString("queue", Json.encodeToString(listOf(pending))).putBoolean("usedKey", true).commit())
                saveKey()
                keep = phase == "seed"
            }
            if (phase == "verify" || phase == "both") {
                val setup = RemoteLibrarySetup(isolated, this)
                assertNull(setup.restoreError)
                assertEquals(profile, setup.state)
                assertTrue(setup.usedKey)
                val upload = setup.queue.snapshot().single()
                assertEquals(id, upload.operationId)
                assertTrue(upload.uncertain)
                CloudVault(isolated).read(profile.binding)
                for (v in versions) verify(v)
            }
        } finally {
            if (!keep) {
                CloudVault(isolated).clear()
                for (v in versions) app.deleteDatabase("$name-$v.db")
                app.deleteSharedPreferences(name)
            }
        }
    }
}
