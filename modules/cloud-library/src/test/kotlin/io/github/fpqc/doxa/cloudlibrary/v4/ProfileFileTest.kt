package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.BookGeneration
import io.github.fpqc.doxa.cloudlibrary.v3.canonical
import io.github.fpqc.doxa.cloudlibrary.v3.decode
import io.github.fpqc.doxa.cloudlibrary.v3.sha
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ProfileFileTest {
    private val library = "10000000-0000-4000-8000-000000000001"
    private val owner = "20000000-0000-4000-8000-000000000002"
    private val other = "30000000-0000-4000-8000-000000000003"
    private val book = BookGeneration(library, "f".repeat(64), "40000000-0000-7000-8000-000000000004")
    private val notes = ProfileFile(ProfileKind.NOTES, book)
    private val payload = buildJsonObject { put("z", "two"); put("a", 1) }

    @Test fun roundTripUsesBoundPathsAndCanonicalPayload() {
        val folder = "books/${book.bookHash}/${book.generationId}/"
        val paths = mapOf(
            ProfileKind.PROGRESS to folder + "progress.json",
            ProfileKind.NOTES to folder + "notes.json",
            ProfileKind.INK to folder + "ink.json",
            ProfileKind.VISIBILITY to folder + "visibility.json",
            ProfileKind.BOOKSHELVES to "bookshelves.json",
            ProfileKind.METADATA to "${book.bookHash}.${book.generationId}.json"
        )
        for ((kind, path) in paths) {
            val shelves = kind == ProfileKind.BOOKSHELVES
            val file = ProfileFile(kind, if (shelves) null else book)
            assertEquals(path, file.relativePath())
            assertEquals(kind != ProfileKind.METADATA, "profileId" in decode(file.encode(library, owner, 7, payload)))
            val bytes = file.encode(library, owner, 7, payload)
            val expected = """{"a":1,"z":"two"}""".encodeToByteArray().sha()
            assertEquals(ProfileValue(7, expected, payload), file.decode(library, owner, bytes))
            assertEquals(!shelves, "generationId" in decode(bytes))
            assertEquals(!shelves, "bookHash" in decode(bytes))
            assertThrows(IllegalArgumentException::class.java) { ProfileFile(kind, if (shelves) book else null) }
        }
    }

    @Test fun rejectWrongBindingsMalformedHeadersAndMutatedPayload() {
        val bytes = notes.encode(library, owner, 1, payload)
        val original = decode(bytes)
        fun reject(input: ByteArray) {
            assertThrows(IllegalArgumentException::class.java) { notes.decode(library, owner, input) }
        }
        for ((name, bad) in listOf(
            "schema" to JsonPrimitive(3), "kind" to JsonPrimitive("ink"),
            "profileId" to JsonPrimitive(other), "libraryId" to JsonPrimitive(other),
            "generationId" to JsonPrimitive(book.generationId.dropLast(1) + "5"),
            "bookHash" to JsonPrimitive("b".repeat(64)), "extra" to JsonNull,
            "revision" to JsonPrimitive("1"), "revision" to JsonPrimitive(0),
            "payloadDigest" to JsonPrimitive("0".repeat(64)), "payload" to JsonArray(emptyList())
        )) reject(JsonObject(original + (name to bad)).canonical())
        reject(JsonObject(original - "profileId").canonical())
        reject(bytes + ' '.code.toByte())
        reject(bytes.decodeToString().replaceFirst("{", """{"schema":4,""").encodeToByteArray())
        assertThrows(IllegalArgumentException::class.java) { notes.decode(library, other, bytes) }
        assertThrows(IllegalArgumentException::class.java) { notes.encode(other, owner, 1, payload) }
        assertThrows(IllegalArgumentException::class.java) { notes.encode(library, "../owner", 1, payload) }
        assertThrows(IllegalArgumentException::class.java) { notes.encode(library, owner, -1, payload) }
        assertThrows(IllegalArgumentException::class.java) { notes.encode(library, owner, 9007199254740992L, payload) }
    }

    @Test fun limitsCountEnvelopeAndUtf8BytesAndRejectUnreadableNesting() {
        val file = ProfileFile(ProfileKind.PROGRESS, book)
        fun encode(text: String) = file.encode(library, owner, 1, JsonPrimitive(text))
        val available = 256 * 1024 - encode("").size
        val exact = "x".repeat(available)
        val bytes = encode(exact)
        assertEquals(256 * 1024, bytes.size)
        assertEquals(JsonPrimitive(exact), file.decode(library, owner, bytes).payload)
        assertThrows(IllegalArgumentException::class.java) { encode(exact.dropLast(1) + "\u00e9") }
        assertThrows(IllegalArgumentException::class.java) { file.decode(library, owner, bytes + 0.toByte()) }
        var nested: JsonElement = JsonNull
        repeat(31) { nested = JsonArray(listOf(nested)) }
        val deepest = file.encode(library, owner, 1, nested)
        assertEquals(nested, file.decode(library, owner, deepest).payload)
        assertThrows(IllegalArgumentException::class.java) {
            file.encode(library, owner, 1, JsonArray(listOf(nested)))
        }
    }
}
