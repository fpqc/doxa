package io.github.fpqc.doxa.data

import android.content.ContextWrapper
import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.shared.SharedAudiobookChapter
import io.github.fpqc.doxa.shared.SharedAudiobookChapterSource
import io.github.fpqc.doxa.shared.SharedAudiobookGroupingMode
import io.github.fpqc.doxa.shared.SharedAudiobookProbe
import io.github.fpqc.doxa.shared.planSharedAudiobookImport
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AudiobookRowIdsTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = Files.createTempDirectory(app.cacheDir.toPath(), "audio-rows-").toFile()
    private val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
    private val dao = db.audiobookDao()
    private val importer = AudiobookImporter(object : ContextWrapper(app) {
        override fun getFilesDir() = root
    }, db)

    @After
    fun close() {
        db.close()
        root.deleteRecursively()
    }

    // Only media probing is synthetic. Run the real planner, file copy, merge and Room transaction.
    private fun plan(album: String, vararg tracks: Int, embedded: Boolean = false) =
        planSharedAudiobookImport(
            probes = tracks.map { index ->
                val source = File(root, "$album-$index.m4b").apply { writeText("$album/$index") }
                SharedAudiobookProbe(
                    sourceUri = Uri.fromFile(source).toString(), displayName = source.name,
                    album = album, trackNumber = index, durationMs = 10_000,
                    chapters = if (embedded) listOf(
                        SharedAudiobookChapter(
                            chapterId = "", title = "Scene $index", startMs = 500,
                            source = SharedAudiobookChapterSource.EMBEDDED,
                        ),
                    ) else emptyList(),
                )
            },
            mode = SharedAudiobookGroupingMode.SINGLE_BOOK,
        ).books.single()

    @Test
    fun collidingPlanIdsKeepSeparateFilesPartsAndChaptersAcrossAppends() = runBlocking {
        // Both pairs have the same 31-based hash even after lowercase normalization.
        val planA = plan("an", 1, 2)
        val planB = plan("c0", 1, 2)
        assertNotEquals(planA.importKey, planB.importKey)
        assertEquals(planA.bookId, planB.bookId)
        val a = importer.commit(planA)
        val original = dao.findById(a.audio.bookId)
        val b = importer.commit(planB)
        assertNotEquals(a.audio.bookId, b.audio.bookId)
        assertEquals(original, dao.findById(a.audio.bookId))
        assertTrue(a.parts.map { it.partId }.intersect(b.parts.map { it.partId }.toSet()).isEmpty())

        for (before in listOf(a, b)) {
            val album = requireNotNull(before.audio.album)
            val after = importer.commit(plan(album, 3))
            assertEquals(before.audio.bookId, after.audio.bookId)
            assertEquals(before.chapters, after.chapters.take(2))
            val saved = requireNotNull(dao.findById(after.audio.bookId))
            assertEquals(3, saved.parts.size)
            assertEquals(3, saved.chapters.size)
            saved.parts.forEach { part ->
                assertEquals("$album/" + part.trackNumber, File(part.filePath).readText())
                assertEquals(part.startOffsetMs, saved.chapters.single { it.partId == part.partId }.startMs)
            }
        }
        assertTrue(runCatching { dao.insertParts(listOf(a.parts.first().copy(bookId = b.audio.bookId))) }.isFailure)
        assertEquals(3, dao.findById(a.audio.bookId)?.chapters?.size)
    }

    @Test
    fun mergePreservesLegacyPartAndMapsIncomingEmbeddedChapterToItsOwnPart() = runBlocking {
        val first = importer.commit(plan("Alpha", 1, embedded = true))
        dao.deletePartsForBook(first.audio.bookId)
        val legacy = first.parts.single().copy(partId = "part-0")
        dao.insertParts(listOf(legacy))
        dao.insertChapters(listOf(first.chapters.single().copy(chapterId = "ch-0-0", partId = legacy.partId)))
        val other = importer.commit(plan("Bravo", 1, embedded = true))
        importer.commit(plan("Alpha", 2, embedded = true))
        val saved = requireNotNull(dao.findById(first.audio.bookId))
        val chapters = saved.chapters.sortedBy { it.startMs }
        assertEquals(listOf("Scene 1", "Scene 2"), chapters.map { it.title })
        assertEquals(listOf(500L, 10_500L), chapters.map { it.startMs })
        assertEquals("ch-0-0", chapters.first().chapterId)
        assertEquals("part-0", chapters.first().partId)
        assertEquals(saved.parts.single { it.trackNumber == 2 }.partId, chapters.last().partId)
        assertEquals(other.chapters, dao.findById(other.audio.bookId)?.chapters)
    }

    @Test
    fun failedAppendRollsBackRowsAndOnlyRemovesFilesCreatedByThisImport() = runBlocking {
        val first = importer.commit(plan("Alpha", 1, 2))
        val before = dao.findById(first.audio.bookId)
        val directory = requireNotNull(File(first.audio.filePath).parentFile)
        File(directory, "cover.jpg").writeText("existing")
        File(directory, "bookmarks.json").writeText("existing")
        fun contents() = directory.listFiles()!!.associate { it.name to it.readText() }
        val files = contents()
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_chapter BEFORE INSERT ON audiobook_chapters " +
                "BEGIN SELECT RAISE(ABORT, 'injected failure'); END",
        )
        val next = plan("Alpha", 3)
        val covers = mapOf(next.parts.single().sourceUri to "new".encodeToByteArray())
        assertTrue(runCatching { importer.commit(next, covers) }.isFailure)
        assertEquals(before, dao.findById(first.audio.bookId))
        assertEquals(files, contents())
    }
}
