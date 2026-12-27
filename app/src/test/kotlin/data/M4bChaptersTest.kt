package io.github.fpqc.doxa.data

import io.github.fpqc.doxa.shared.SharedAudiobookChapter
import io.github.fpqc.doxa.shared.SharedAudiobook
import io.github.fpqc.doxa.shared.SharedAudiobookChapterSource
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class M4bChaptersTest {
    @Test
    fun neroChaptersUseHundredNanosecondTicksAndEndAtDuration() {
        for (version in 0..1) {
            val chapters = read(box("moov", nero(version)))
            assertEquals(listOf("Intro", "Café"), chapters.map { it.title })
            assertEquals(listOf(0L, 1500L), chapters.map { it.startMs })
            assertEquals(listOf(1500L, 5000L), chapters.map { it.endMs })
            assertTrue(chapters.all { it.source == SharedAudiobookChapterSource.EMBEDDED })
        }
    }

    @Test
    fun referencedTextTrackUsesOffsetsRunLengthsAndMediaClock() {
        val chapters = read(quickTime())
        assertEquals(listOf("A", "Bé", "C"), chapters.map { it.title })
        assertEquals(listOf(0L, 1000L, 2000L), chapters.map { it.startMs })
        assertEquals(listOf(1000L, 2000L, 5000L), chapters.map { it.endMs })
    }

    @Test
    fun leadingEmptyEditUsesMovieClockAndBrokenNeroFallsBackToText() {
        val chapters = read(quickTime(withGap = true, userData = nero(1, second = -1L)))
        assertEquals(listOf(500L, 1500L, 2500L), chapters.map { it.startMs })
    }

    @Test
    fun invalidTablesAndUnrelatedSubtitlesDoNotBecomeChapters() {
        assertTrue(read(quickTime(trackId = 9)).isEmpty())
        assertTrue(read(quickTime(chunkStart = 0)).isEmpty())
        assertTrue(read(quickTime(sampleCount = Int.MAX_VALUE)).isEmpty())
        assertTrue(read(quickTime().dropLast(1).toByteArray()).isEmpty())
        assertTrue(read(box("moov", nero(1, second = 0L))).isEmpty())
        assertTrue(read(box("moov", nero(1, second = 60_000_000L))).isEmpty())
        assertTrue(read(box("moov", ints(-1))).isEmpty())
    }

    @Test
    fun legacyFileGetsChaptersWithoutReplacingUserChaptersOrWritingToDisk() {
        val file = File.createTempFile("existing", ".m4b")
        try {
            val original = quickTime()
            file.writeBytes(original)
            val book = SharedAudiobook(
                bookId = "legacy", filePath = file.path, title = "Old", format = "M4B",
                durationMs = 5000, addedAt = 1,
            )
            assertEquals(listOf("A", "Bé", "C"), book.localChapterFallback().map { it.title })
            val manual = SharedAudiobookChapter("x", "Personal", 0, source = SharedAudiobookChapterSource.MANUAL)
            assertTrue(book.copy(chapters = listOf(manual)).localChapterFallback().isEmpty())
            assertTrue(original.contentEquals(file.readBytes()))
        } finally {
            file.delete()
        }
    }

    private fun read(data: ByteArray): List<SharedAudiobookChapter> {
        val file = File.createTempFile("chapters", ".m4b")
        try {
            file.writeBytes(data)
            return file.inputStream().channel.use { channel ->
                readM4bChapters(channel, 5000).also { assertEquals(0L, channel.position()) }
            }
        } finally {
            file.delete()
        }
    }

    private fun nero(version: Int, second: Long = 15_000_000L) = box("udta", box("chpl", bytes {
        writeInt(version shl 24)
        if (version == 1) writeInt(0)
        writeByte(2)
        writeLong(0L)
        writeByte(5)
        writeBytes("Intro")
        writeLong(second)
        writeByte(5)
        write("Café".encodeToByteArray())
    }))

    private fun quickTime(
        trackId: Int = 2,
        chunkStart: Long = 8,
        sampleCount: Int = 3,
        withGap: Boolean = false,
        userData: ByteArray = byteArrayOf(),
    ): ByteArray {
        val mdat = box("mdat", bytes {
            writeUTF("A")
            writeUTF("Bé")
            writeInt(0) // unrelated bytes between chunks
            writeUTF("C")
        })
        val audio = box(
            "trak",
            box("tkhd", ints(0, 0, 0, 1)),
            box("mdia", box("hdlr", ints(0, 0), "soun".encodeToByteArray())),
            box("tref", box("chap", ints(trackId))),
        )
        val samples = box(
            "stbl",
            box("stsd", ints(0, 1), box("text")),
            box("stsz", ints(0, 0, sampleCount, 3, 5, 3)),
            box("stts", ints(0, 2, 2, 22050, 1, 66150)),
            box("stsc", ints(0, 2, 1, 2, 1, 2, 1, 1)),
            box("co64", ints(0, 2), bytes { writeLong(chunkStart); writeLong(20) }),
        )
        val edits = if (withGap) {
            box("edts", box("elst", ints(0, 2, 300, -1, 65536, 2700, 0, 65536)))
        } else {
            byteArrayOf()
        }
        val text = box(
            "trak",
            box("tkhd", ints(0, 0, 0, 2)),
            edits,
            box("mdia", box("mdhd", ints(1 shl 24, 0, 0, 0, 0, 22050)), box("minf", samples)),
        )
        return mdat + box("moov", box("mvhd", ints(0, 0, 0, 600)), audio, text, userData)
    }

    private fun ints(vararg values: Int) = bytes { values.forEach { writeInt(it) } }

    private fun box(type: String, vararg payload: ByteArray) = bytes {
        writeInt(8 + payload.sumOf { it.size })
        writeBytes(type)
        payload.forEach { write(it) }
    }

    private fun bytes(block: DataOutputStream.() -> Unit): ByteArray =
        ByteArrayOutputStream().also { DataOutputStream(it).use(block) }.toByteArray()
}
