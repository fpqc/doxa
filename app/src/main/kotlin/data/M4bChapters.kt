package io.github.fpqc.doxa.data

import io.github.fpqc.doxa.shared.SharedAudiobook
import io.github.fpqc.doxa.shared.SharedAudiobookChapter
import java.io.File
import io.github.fpqc.doxa.shared.SharedAudiobookChapterSource
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** Older imports have no embedded chapter rows. Inspect only the local copy on player open. */
internal fun SharedAudiobook.localChapterFallback(): List<SharedAudiobookChapter> {
    if (parts.size > 1 || chapters.size > 1 || chapters.any { it.source != SharedAudiobookChapterSource.PART }) {
        return emptyList()
    }
    val part = parts.singleOrNull()
    val file = File(part?.filePath ?: filePath)
    if (!file.extension.equals("m4b", true) && !file.extension.equals("m4a", true)) return emptyList()
    return try {
        file.inputStream().channel.use { readM4bChapters(it, durationMs) }.mapIndexed { index, chapter ->
            chapter.copy(chapterId = "$bookId-embedded-$index", partId = part?.partId)
        }
    } catch (_: java.io.IOException) {
        emptyList()
    }
}

/** Optional metadata. Never scan audio bytes, spool a pipe, or reject a playable file for a bad table. */
internal fun readM4bChapters(channel: FileChannel, durationMs: Long): List<SharedAudiobookChapter> =
    try {
        M4bChapters(channel, durationMs).read()
    } catch (_: Exception) {
        emptyList()
    }

private const val MAX_CHAPTERS = 4096
private const val MAX_TEXT_SAMPLE = 8192

private class M4bChapters(private val channel: FileChannel, private val durationMs: Long) {
    private data class Box(val type: String, val start: Long, val end: Long)
    private data class Entry(val startMs: Long, val title: String)

    private var remainingBytes = 2 * 1024 * 1024
    private var remainingReads = 12_000

    private fun bytes(at: Long, length: Long): ByteBuffer {
        require(length in 1..remainingBytes.toLong())
        remainingBytes -= length.toInt()
        val data = ByteBuffer.allocate(length.toInt())
        while (data.hasRemaining()) {
            require(--remainingReads >= 0 && channel.read(data, at + data.position()) > 0)
        }
        data.flip()
        return data
    }

    private fun Box.payload(limit: Long = end - start) = bytes(start, minOf(limit, end - start))
    private fun ByteBuffer.uint() = int.toLong() and 0xffff_ffffL
    private fun ByteBuffer.fourCC() = String(ByteArray(4).also { get(it) }, Charsets.ISO_8859_1)
    private fun List<Box>.box(type: String) = first { it.type == type }
    private fun ByteBuffer.count() = int.also { require(it in 1..MAX_CHAPTERS) }

    private fun Box.children(): List<Box> = buildList {
        var pos = start
        while (end - pos >= 8) {
            val header = bytes(pos, 8)
            val length = header.uint()
            val type = header.fourCC()
            val headerSize = if (length == 1L) 16L else 8L
            require(end - pos >= headerSize)
            val size = when (length) {
                0L -> end - pos
                1L -> bytes(pos + 8, 8).long
                else -> length
            }
            require(size in headerSize..(end - pos))
            add(Box(type, pos + headerSize, pos + size))
            pos += size
        }
    }

    fun read(): List<SharedAudiobookChapter> {
        val root = Box("", 0, channel.size()).children()
        val movie = root.box("moov").children()
        val nero = try {
            val chpl = movie.box("udta").children().box("chpl")
            chapters(neroEntries(chpl.payload(70_000)))
        } catch (_: Exception) {
            null
        }
        // Nero's 8-bit count can truncate a long track. Prefer the full referenced track in that case.
        if (nero != null && nero.size < 255) return nero
        return try {
            val media = root.filter { it.type == "mdat" }
            require(media.size in 1..32)
            chapters(textEntries(movie, media))
        } catch (_: Exception) {
            nero.orEmpty()
        }
    }

    private fun chapters(entries: List<Entry>): List<SharedAudiobookChapter> {
        require(entries.isNotEmpty())
        return entries.mapIndexed { index, entry ->
            val end = entries.getOrNull(index + 1)?.startMs ?: durationMs.takeIf { it > 0 }
            require(entry.startMs >= 0 && (end == null || entry.startMs < end))
            SharedAudiobookChapter(
                chapterId = "", // The import planner assigns IDs and offsets across parts.
                title = entry.title,
                startMs = entry.startMs,
                endMs = end,
                source = SharedAudiobookChapterSource.EMBEDDED,
            )
        }
    }

    private fun ByteBuffer.title(length: Int): String {
        require(length <= remaining())
        val text = ByteArray(length).also { get(it) }
        val charset = if (length >= 2 && text[0] == 0xfe.toByte() && text[1] == 0xff.toByte()) {
            Charsets.UTF_16BE
        } else {
            Charsets.UTF_8
        }
        return String(text, charset).removePrefix("\uFEFF").trimEnd('\u0000').trim()
    }

    private fun neroEntries(data: ByteBuffer): List<Entry> = with(data) {
        val version = int ushr 24
        require(version in 0..1)
        if (version == 1) int // reserved
        List(get().toInt() and 255) {
            val ticks = long.also { require(it >= 0) }
            Entry(ticks / 10_000, title(get().toInt() and 255))
        }
    }

    /** tkhd track ID and mdhd/mvhd timescale follow two version-dependent timestamps. */
    private fun Box.afterTimestamps(): Long = with(payload(24)) {
        position(when (int ushr 24) {
            0 -> 12
            1 -> 20
            else -> error("Unknown media header")
        })
        uint()
    }

    /** One linear edit with an optional leading gap. Edit durations use the movie clock. */
    private fun editOffset(movie: List<Box>, track: List<Box>, mediaScale: Long): Long {
        val edits = track.firstOrNull { it.type == "edts" }?.children()?.box("elst") ?: return 0
        val data = edits.payload(48)
        val version = data.int ushr 24
        require(version in 0..1)
        val count = data.int
        require(count in 1..2)
        var gapMs = 0L
        repeat(count) { index ->
            val duration = if (version == 1) data.long else data.uint()
            val start = if (version == 1) data.long else data.int.toLong()
            require(data.int == 0x10000) // normal playback rate
            if (index + 1 == count) {
                require(start in 0..Long.MAX_VALUE / 1000)
                return gapMs - start * 1000 / mediaScale
            }
            require(start == -1L && duration in 0..Long.MAX_VALUE / 1000)
            gapMs = duration * 1000 / movie.box("mvhd").afterTimestamps()
        }
        error("Missing media edit")
    }

    private fun textEntries(movie: List<Box>, media: List<Box>): List<Entry> {
        val tracks = movie.filter { it.type == "trak" }.map { it.children() }
        // Ignore lyrics and captions. Only follow an audio track's chap reference.
        val reference = tracks.firstNotNullOf { track ->
            val refs = track.firstOrNull { it.type == "tref" }?.children()
            val chap = refs?.firstOrNull { it.type == "chap" } ?: return@firstNotNullOf null
            val handler = track.box("mdia").children().box("hdlr").payload(12)
            handler.position(8)
            if (handler.fourCC() == "soun") chap.payload(4).uint() else null
        }
        val track = tracks.first { it.box("tkhd").afterTimestamps() == reference }
        val mdia = track.box("mdia").children()
        val timescale = mdia.box("mdhd").afterTimestamps().also { require(it > 0) }
        val shift = editOffset(movie, track, timescale)
        val table = mdia.box("minf").children().box("stbl").children()
        val description = table.box("stsd").payload(16)
        description.position(12)
        require(description.fourCC() in setOf("text", "tx3g"))
        require(table.none { it.type == "ctts" })

        val sizes = table.box("stsz").payload()
        sizes.position(4)
        val fixed = sizes.int
        val count = sizes.count()
        val starts = LongArray(count)
        val timing = table.box("stts").payload()
        timing.position(4)
        var ticks = 0L
        var index = 0
        repeat(timing.count()) {
            val run = timing.count()
            val delta = timing.uint()
            require(run <= count - index)
            repeat(run) {
                starts[index++] = (ticks * 1000 / timescale + shift).coerceAtLeast(0)
                ticks += delta
            }
        }
        require(index == count)

        val offsetBox = table.first { it.type == "stco" || it.type == "co64" }
        val offsets = offsetBox.payload()
        offsets.position(4)
        val chunks = offsets.count()
        val mapping = table.box("stsc").payload()
        mapping.position(4)
        val rows = mapping.count()
        var first = mapping.count()
        require(first == 1)
        val entries = mutableListOf<Entry>()
        repeat(rows) { row ->
            val samples = mapping.count()
            require(mapping.int == 1) // sample description index
            val next = if (row + 1 == rows) chunks + 1 else mapping.count()
            require(next in (first + 1)..(chunks + 1))
            repeat(next - first) {
                var offset = if (offsetBox.type == "co64") offsets.long else offsets.uint()
                require(samples <= count - entries.size)
                repeat(samples) {
                    val size = if (fixed == 0) sizes.int else fixed
                    require(size in 2..MAX_TEXT_SAMPLE)
                    require(media.any { offset >= it.start && offset <= it.end - size })
                    val sample = bytes(offset, size.toLong())
                    entries += Entry(starts[entries.size], sample.title(sample.short.toInt() and 65535))
                    offset += size
                }
            }
            first = next
        }
        require(entries.size == count)
        return entries
    }
}
