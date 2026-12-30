package io.github.fpqc.doxa.data

import androidx.room.Room
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class AudiobookRestoreTest {
    @Test
    fun transferMovesOnlyMatchingPrivatePathsIncludingLateParts() = runTest {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val root = createTempDirectory("audio-transfer").toFile()
        try {
            val files = File(root, "io.example.reader/files")
            val dir = File(files, "audiobooks/ab_1")
            check(dir.mkdirs())
            val original = "/data/user/11/io.example.reader/files/audiobooks/ab_1"
            val first = File(dir, "Part One.mp3").apply { writeText("one") }
            val cover = File(dir, "cover.jpg").apply { writeText("cover") }
            val second = File(dir, "two.mp3")
            val audio = AudiobookEntity(
                bookId = "ab_1", importKey = null, filePath = "$original/${first.name}", format = "MP3",
                title = "Test", author = null, album = null, narrator = null, durationMs = 2000L,
                positionMs = 100L, coverPath = "$original/cover.jpg", addedAt = 20L
            )
            val part = AudiobookPartEntity(
                partId = "a", bookId = audio.bookId, filePath = audio.filePath, fileName = first.name,
                title = "One", durationMs = 1000L, startOffsetMs = 0L, format = audio.format,
                sourceUri = "content://files/original"
            )
            val late = part.copy(partId = "b", fileName = second.name, filePath = "$original/two.mp3", startOffsetMs = 1000L)
            val dao = db.audiobookDao()
            dao.insert(audio)
            dao.insertParts(listOf(part, late))
            val untouched = mapOf(
                "external" to "/sdcard/audiobooks/external/${first.name}",
                "foreign" to "/data/user/11/io.other/files/audiobooks/foreign/${first.name}",
                "nested" to "$original/../nested/${first.name}",
                "different" to "$original/${first.name}"
            ).map { (id, path) ->
                val other = File(files, "audiobooks/$id")
                check(other.mkdir())
                File(other, first.name).writeText("unrelated")
                audio.copy(bookId = id, filePath = path, coverPath = null)
            }
            untouched.forEach { dao.insert(it) }

            AndroidBackupRestoreCoordinator.reconcileDatabase(db, files)
            val restored = audio.copy(filePath = first.absolutePath, coverPath = cover.absolutePath)
            val partial = requireNotNull(dao.findById(audio.bookId))
            assertEquals(restored, partial.audiobook)
            assertEquals(listOf(part.copy(filePath = first.absolutePath), late), partial.parts.sortedBy { it.partId })
            second.writeText("two")
            repeat(2) {
                AndroidBackupRestoreCoordinator.reconcileDatabase(db, files)
                val result = requireNotNull(dao.findById(audio.bookId))
                assertEquals(restored, result.audiobook)
                assertEquals(late.copy(filePath = second.absolutePath), result.parts.single { it.partId == "b" })
                untouched.forEach { assertEquals(it, dao.findById(it.bookId)?.audiobook) }
            }
        } finally {
            db.close()
            root.deleteRecursively()
        }
    }
}
