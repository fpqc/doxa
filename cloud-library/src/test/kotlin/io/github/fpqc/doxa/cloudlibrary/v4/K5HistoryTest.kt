package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import kotlin.uuid.Uuid

/** Compare the same highlights on both layouts, excluding SSH, local persistence and retries. */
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

                // Model the exact uploaded bytes without serializing gigabytes of repeated prefixes.
                // Digests are fixed width. Sorting facts never changes the total encoded length.
                val rows = mutableListOf<JsonElement>()
                var upload = 0L
                var revision = 0L
                var content = 0L
                var size = 0L
                for (i in pushes.first().indices) for (device in pushes) {
                    for (event in device[i]) {
                        val row = decode(event.row()).getValue("event")
                        content += row.canonical().size
                        rows.add(row)
                    }
                    revision++
                    size = notes.encode(library, profile, revision, emptyPayload).size + content + rows.size - 1
                    upload += size
                    if (revision == 1L || revision == 10L || revision == 1000L)
                        assertEquals(size, notes.encode(library, profile, revision, JsonArray(rows)).size.toLong())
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
                println("K5 history events=$count devices=$devices batch=$batch " +
                    "v3Files=${encoded.size} v3Bytes=${encoded.sumOf { it.size }} v3Ms=$v3Ms " +
                    "v4Writes=$revision v4ModeledUpload=$upload v4Bytes=$size v4Ms=$v4Ms")
            }
        }
    }
}
