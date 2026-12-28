package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import kotlin.uuid.Uuid

internal fun noteVersion(book: BookGeneration, text: String, previous: JsonObject? = null): JsonObject {
    val writer = EventWriter(book, UUID.randomUUID().toString(), true)
    val id = Uuid.generateV7().toString()
    val item = previous?.text("itemId") ?: Uuid.generateV7().toString()
    val event = requireNotNull(writer.draft(EventClock(1700000000000L, 0), 1, "note", item,
        previous?.long("createdAtMillis"), buildJsonObject {
            put("versionId", id)
            put("text", text)
            putJsonArray("supersedes") { previous?.let { add(it.text("eventId")) } }
        }, id))
    return decode(event.row()).getValue("event").jsonObject
}

class NotesLayoutTest {
    private val library = UUID.randomUUID().toString()
    private val owner = UUID.randomUUID().toString()
    private val book = BookGeneration(library, "e".repeat(64), Uuid.generateV7().toString())
    private val notes = ProfileFile(ProfileKind.NOTES, book)

    @Test fun lateEventsSortAcrossSealsAndUnpartitionedHistoriesRemainReadable() {
        val chunks = mutableMapOf<String, ByteArray>()
        val rows = List(3) { noteVersion(book, "α".repeat(9000)) }.sortedBy { it.text("eventId") }
        val prior = notes.encode(library, owner, 1, JsonArray(rows.takeLast(1)))
        val stored = NotesLayout.read(notes, owner, prior) { error("Unexpected chunk read") }
        val payload = JsonArray(rows)
        val existing = stored.notes.append(JsonArray(listOf(rows[1]))) { id, raw -> chunks[id] = raw }
        val layout = existing.append(JsonArray(rows.take(1))) { id, raw -> chunks[id] = raw }
        assertEquals(existing.chunks, layout.chunks.take(2))
        assertEquals(3, layout.chunks.size)
        assertTrue(layout.tail.isEmpty())
        val new = noteVersion(book, "More")
        val extended = layout.append(JsonArray(listOf(new))) { _, _ -> error("Unexpected chunk write") }
        assertEquals(layout.chunks, extended.chunks)
        val final = notes.merge(library, payload, JsonArray(listOf(new)))
        val head = extended.head(notes, owner, 4, final.canonical().sha())
        val restored = NotesLayout.read(notes, owner, head) { chunks.getValue(it) }
        assertEquals(extended, restored.notes)
        assertEquals(final, restored.value.payload)
        notes.validate(library, restored.value, stored.value)
    }

    @Test fun validateTheWholeManifestBeforeLookupAndRejectDamagedHistory() {
        val large = noteVersion(book, "A".repeat(17000))
        val small = noteVersion(book, "B")
        val batch = JsonArray(listOf(large)).canonical()
        val layout = NotesLayout(listOf(batch.sha()))
        val head = layout.head(notes, owner, 2, batch.sha())
        val restored = NotesLayout.read(notes, owner, head) { batch }
        assertEquals(JsonArray(listOf(large)), restored.value.payload)
        assertTrue(restored.notes.tail.isEmpty())
        fun reject(bytes: ByteArray, load: (String) -> ByteArray = { error("Unexpected chunk read") }) {
            assertThrows(IllegalArgumentException::class.java) { NotesLayout.read(notes, owner, bytes, load) }
        }
        val fields = decode(head)
        fun refs(vararg ids: String) = JsonObject(fields + ("sealed" to JsonArray(ids.map(::JsonPrimitive)))).canonical()
        reject(refs())
        reject(refs(batch.sha(), "../elsewhere"))
        reject(refs(batch.sha(), batch.sha()))
        reject(JsonObject(fields + ("profileId" to JsonPrimitive(UUID.randomUUID().toString()))).canonical())
        reject(head) { batch.copyOf().also { it[0] = 0 } }
        reject(layout.head(notes, owner, 2, "0".repeat(64))) { batch }
        val duplicate = layout.copy(tail = JsonArray(listOf(large)))
        reject(duplicate.head(notes, owner, 2, batch.sha()))

        val sorted = listOf(small, large).sortedBy { it.text("eventId") }
        val reversed = JsonArray(sorted.reversed()).canonical()
        reject(refs(reversed.sha())) { reversed }
        val oversized = JsonArray(List(2) { large }).canonical()
        reject(refs(oversized.sha())) { oversized }
        val tiny = JsonArray(listOf(small)).canonical()
        reject(refs(tiny.sha())) { tiny }
    }

    @Test fun aDetachedChunkStillCountsItsEnvelopeInTheNestingBudget() {
        var data: JsonElement = JsonPrimitive("x".repeat(17000))
        repeat(30) { data = JsonArray(listOf(data)) }
        val row = buildJsonObject {
            put("eventId", Uuid.generateV7().toString())
            put("nested", data)
        }
        val batch = JsonArray(listOf(row)).canonical()
        assertEquals(listOf(row), decodeCanonicalElement(batch).jsonArray)
        val head = NotesLayout(listOf(batch.sha())).head(notes, owner, 1, batch.sha())
        assertThrows(IllegalArgumentException::class.java) {
            NotesLayout.read(notes, owner, head) { batch }
        }
    }

    @Test fun repeatedIdsAcrossDistinctSealsCannotBeCollapsedDuringReconstruction() {
        val (small, first, second) = List(3) { noteVersion(book, "A") }.sortedBy { it.text("eventId") }
        fun padded(row: JsonObject): JsonObject {
            val payload = row.getValue("payload").jsonObject
            return JsonObject(row + ("payload" to JsonObject(payload + ("text" to JsonPrimitive("Z".repeat(17000))))))
        }
        val rows = listOf(small, padded(first), padded(second))
        val chunks = rows.drop(1).map { JsonArray(listOf(small, it)).canonical() }.associateBy { it.sha() }
        val layout = NotesLayout(chunks.keys.toList())
        val head = layout.head(notes, owner, 2, JsonArray(rows).canonical().sha())
        assertThrows(IllegalArgumentException::class.java) {
            NotesLayout.read(notes, owner, head) { chunks.getValue(it) }
        }
    }

    @Test fun sealedDataCountsAgainstTheSameLogicalEnvelopeLimit() {
        val chunks = linkedMapOf<String, ByteArray>()
        repeat(32) {
            val id = Uuid.generateV7().toString()
            fun row(n: Int) = buildJsonObject { put("eventId", id); put("text", "a".repeat(n)) }
            val body = row(262144 - row(0).canonical().size)
            val bytes = JsonArray(listOf(body)).canonical()
            chunks[bytes.sha()] = bytes
        }
        val head = NotesLayout(chunks.keys.toList()).head(notes, owner, 1, "0".repeat(64))
        assertThrows(ProfileOverflow::class.java) {
            NotesLayout.read(notes, owner, head) { chunks.getValue(it) }
        }
    }
}
