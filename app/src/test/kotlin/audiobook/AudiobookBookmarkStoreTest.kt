package io.github.fpqc.doxa.audiobook

import io.github.fpqc.doxa.shared.SharedAudiobookPart
import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AudiobookBookmarkStoreTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun reopenRenameAndDeletePreserveOrderAndOtherBooks() {
        files.newFolder("audiobooks", "first")
        files.newFolder("audiobooks", "second")
        val first = AudiobookBookmarkStore(files.root, "first")
        val second = AudiobookBookmarkStore(files.root, "second")
        assertEquals(emptyMap<Long, String>(), first.read())
        first.edit(50_001L, "  🦊 “Scene”  ")
        first.edit(0L, "")
        second.edit(0L, "Another title")
        val reopened = AudiobookBookmarkStore(files.root, "first")
        assertEquals(listOf(0L, 50_001L), reopened.read().keys.toList())
        assertEquals("🦊 “Scene”", reopened.read()[50_001L])
        reopened.edit(50_001L, "New label")
        first.edit(0L, null)
        assertEquals(mapOf(50_001L to "New label"), reopened.read())
        reopened.edit(50_001L, null)
        assertEquals(emptyMap<Long, String>(), first.read())
        assertEquals(mapOf(0L to "Another title"), second.read())
    }

    @Test fun partBoundaryAndLongAbsoluteOffsetRoundTrip() {
        files.newFolder("audiobooks", "book")
        val start = Int.MAX_VALUE.toLong() + 5_000L
        val parts = listOf(
            SharedAudiobookPart("1", "a.mp3", "a.mp3", "A", start, 0L),
            SharedAudiobookPart("2", "b.mp3", "b.mp3", "B", 90_000L, start),
        )
        val store = AudiobookBookmarkStore(files.root, "book")
        for (position in listOf(start - 1, start, start + 123L)) store.edit(position, "")
        val marks = AudiobookBookmarkStore(files.root, "book").read().keys.toList()
        assertEquals(listOf(start - 1, start, start + 123L), marks)
        assertEquals(listOf(0, 1, 1), marks.map { audiobookPartIndexAt(parts, it) })
        assertEquals(123L, marks.last() - parts[1].startOffsetMs)
    }

    @Test fun removalDoesNotAllowALateSaveToRecreateTheBook() {
        val dir = files.newFolder("audiobooks", "book")
        val store = AudiobookBookmarkStore(files.root, "book")
        store.edit(39L, "Before deletion")
        dir.deleteRecursively()
        assertThrows(IOException::class.java) { store.edit(40L, "Late save") }
        assertFalse(dir.exists())
        files.newFolder("audiobooks", "book")
        assertEquals(emptyMap<Long, String>(), store.read())
    }

    @Test fun invalidInputAndDamagedDataAreNeverWrittenOver() {
        val dir = files.newFolder("audiobooks", "book")
        val store = AudiobookBookmarkStore(files.root, "book")
        assertThrows(IllegalArgumentException::class.java) { store.edit(-1L, "") }
        assertThrows(IllegalArgumentException::class.java) { store.edit(1L, "x".repeat(101)) }
        assertThrows(IllegalArgumentException::class.java) { AudiobookBookmarkStore(files.root, "..").read() }
        val file = File(dir, "bookmarks.json")
        file.writeText("{")
        assertThrows(IllegalArgumentException::class.java) { store.edit(0L, "new") }
        assertEquals("{", file.readText())
    }

    @Test fun partRelativeMarksFollowReorderingAndStaleSheetKeepsNewMarks() {
        files.newFolder("audiobooks", "book")
        val b = SharedAudiobookPart("b", "b.mp3", "b.mp3", "B", 1_000L, 0L)
        val c = SharedAudiobookPart("c", "c.mp3", "c.mp3", "C", 2_000L, 1_000L)
        val stale = AudiobookBookmarkStore(files.root, "book", listOf(b, c))
        stale.edit(120L, "B")
        stale.edit(1_000L, "C boundary")

        val a = SharedAudiobookPart("a", "a.mp3", "a.mp3", "A", 3_000L, 0L)
        val fresh = AudiobookBookmarkStore(
            files.root, "book",
            listOf(a, c.copy(startOffsetMs = 3_000L), b.copy(startOffsetMs = 5_000L)),
        )
        assertEquals(mapOf(3_000L to "C boundary", 5_120L to "B"), fresh.read())
        fresh.edit(120L, "A")
        stale.edit(120L, "B renamed")
        stale.edit(1_000L, null)
        assertEquals(mapOf(120L to "A", 5_120L to "B renamed"), fresh.read())
    }

    @Test fun damagedLegacyBookmarkFileBlocksConversionWithoutOverwritingIt() {
        val dir = files.newFolder("audiobooks", "book")
        val file = File(dir, "bookmarks.json")
        file.writeText("""{"-1":"bad"}""")
        val part = SharedAudiobookPart("p", "a.mp3", "a.mp3", "A", 1_000L, 0L)
        val store = AudiobookBookmarkStore(files.root, "book", listOf(part))
        assertThrows(IllegalArgumentException::class.java) { store.anchorLegacyMarks() }
        assertEquals("""{"-1":"bad"}""", file.readText())
    }
}
