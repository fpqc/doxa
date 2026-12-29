package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import kotlin.uuid.Uuid

/**
 * Compare successful upload bodies for identical edits and sync boundaries. Each writer
 * sees the prior commit. Exclude reads, SSH framing, retries, local storage and filesystem
 * allocation. Multi-device SFTP models a serialized handoff with no concurrent writers.
 */
class K5HistoryTest {
    private val library = UUID.randomUUID().toString()
    private val profile = UUID.randomUUID().toString()
    private val book = BookGeneration(library, "b".repeat(64), Uuid.generateV7().toString())
    private val notes = ProfileFile(ProfileKind.NOTES, book)

    @Test fun compareHistoryCosts() {
        val full = System.getenv("DOXA_K5_37") == "1"
        for (devices in if (full) listOf(1, 2, 8) else listOf(2)) {
            val count = if (full) 5000 else 64
            val streams = List(devices) {
                val writer = EventWriter(book, UUID.randomUUID().toString(), true)
                List(count / devices) { i ->
                    requireNotNull(writer.draft(EventClock(1800000000000L + i, 0), i + 1L,
                        "highlight", Uuid.generateV7().toString(), null, buildJsonObject {
                            put("action", "create")
                            putJsonObject("fields") {
                                putJsonObject("locator") { put("offset", i) }
                                put("color", i % 5)
                            }
                        }))
                }
            }
            val expected = EventHistory(book, streams.flatten()).project()
            assertEquals(count, expected.items.size)
            for (batch in listOf(1, 64)) {
                val pushes = streams.map { it.chunked(batch) }
                val encoded = mutableListOf<ByteArray>()
                for (events in streams) {
                    val state = StreamState(book, events.first().device)
                    while (state.sequence < events.size) {
                        val i = state.sequence.toInt()
                        val envelope = state.next(events.subList(i, minOf(i + batch, events.size)))
                        state.accept(envelope)
                        encoded += envelope.canonical()
                    }
                }
                var start = System.nanoTime()
                val prior = Journal(book, encoded.map { decode(it) }).history().project()
                val v3Ms = (System.nanoTime() - start) / 1_000_000
                assertEquals(expected, prior)

                // Only the old whole-history control needs a size formula. Encode the
                // actual delta, chunks and head, using a fixed-width digest for sizing.
                val rows = mutableListOf<JsonElement>()
                val chunks = linkedMapOf<String, ByteArray>()
                val placeholder = "0".repeat(64)
                var layout = NotesLayout()
                var wholeUpload = 0L
                var gateUpload = 0L
                var headUpload = 0L
                var headSize = 0
                var revision = 0L
                var content = 0L
                var size = 0L
                for (i in pushes.first().indices) for (device in pushes) {
                    val delta = JsonArray(device[i].map { event ->
                        decode(event.row()).getValue("event")
                    }.sortedBy { it.jsonObject.text("eventId") })
                    rows.addAll(delta)
                    content += delta.sumOf { it.canonical().size }
                    revision++
                    size = notes.encode(library, profile, revision, emptyPayload).size + content + rows.size - 1
                    wholeUpload += size
                    if (revision == 1L || revision == 10L || revision == 1000L)
                        assertEquals(size, notes.encode(library, profile, revision, JsonArray(rows)).size.toLong())

                    gateUpload += notes.encode(library, profile, revision, delta).size
                    layout = layout.append(delta) { hash, bytes ->
                        assertNull(chunks.put(hash, bytes))
                    }
                    headSize = layout.head(notes, profile, revision, placeholder).size
                    headUpload += headSize
                }
                val merged = notes.merge(library, emptyPayload, JsonArray(rows))
                val final = notes.encode(library, profile, revision, merged)
                assertEquals(size, final.size.toLong())
                start = System.nanoTime()
                val value = notes.decode(library, profile, final)
                notes.validate(library, value)
                val view = ReadingData.project(book, value.payload.jsonArray, emptyPayload, emptyPayload)
                val v4Ms = (System.nanoTime() - start) / 1_000_000
                assertEquals(expected, view)
                val head = layout.head(notes, profile, revision, value.digest)
                assertEquals(headSize, head.size)
                val stored = NotesLayout.read(notes, profile, head) { chunks.getValue(it) }
                assertEquals(value, stored.value)
                assertEquals(chunks.keys.toList(), stored.notes.chunks)
                val chunkBytes = chunks.values.sumOf { it.size.toLong() }
                val ownerUpload = headUpload + chunkBytes
                val retained = headSize + chunkBytes
                assertTrue(gateUpload < wholeUpload)
                if (full) assertTrue(ownerUpload < wholeUpload)
                println("K5 history events=$count devices=$devices batch=$batch " +
                    "v3Files=${encoded.size} v3Bytes=${encoded.sumOf { it.size }} v3Ms=$v3Ms " +
                    "v4Writes=$revision v4ModeledUpload=$wholeUpload v4Bytes=$size v4Ms=$v4Ms " +
                    "gateUpload=$gateUpload ownerUpload=$ownerUpload headUpload=$headUpload " +
                    "chunks=${chunks.size} chunkBytes=$chunkBytes headBytes=$headSize retained=$retained")
            }
        }
    }
}
