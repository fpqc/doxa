package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import org.junit.Assert.*
import org.junit.Test

class ReadingDataTest {
    private val now = 1_800_000_000_000L
    private fun id() = Uuid.generateV7().toString()
    private val book = BookGeneration(Uuid.random().toString(), "a".repeat(64), id())
    private val phone = EventWriter(book, "00000000-0000-4000-8000-000000000001", true)
    private val tablet = EventWriter(book, "00000000-0000-4000-8000-000000000002", true)
    private val stroke = id()
    private fun rows(vararg values: JsonObject) = JsonArray(values.toList())
    private val empty = rows()

    // Exercise the same events and locator encoding used by the v3 Android reader.
    private fun event(
        kind: String, sequence: Long, item: String = id(), at: Long = sequence,
        writer: EventWriter = phone, key: String = id(), payload: JsonObjectBuilder.() -> Unit
    ): JsonObject {
        val draft = writer.draft(EventClock(now + at, 0), sequence, kind, item, now, buildJsonObject(payload), key)!!
        return decode(draft.row()).getValue("event").jsonObject
    }

    private fun create(kind: String, type: String? = null, item: String = id(), sequence: Long = 1) =
        event(kind, sequence, item) {
            put("action", "create")
            putJsonObject("fields") {
                if (type != null) put("kind", type)
                putJsonObject("locator") {
                    put("pageIndex", 5)
                    if (type == "INK") putJsonArray("points") {
                        addJsonObject { put("x", "3f800000"); put("y", "40000000") }
                    }
                }
            }
        }

    private fun note(text: String, seq: Long, parent: String? = null, writer: EventWriter = phone): JsonObject {
        val key = id()
        return event("note", seq, stroke, writer = writer, key = key) {
            put("versionId", key)
            put("text", text)
            putJsonArray("supersedes") { if (parent != null) add(parent) }
        }
    }

    @Test fun eventsConvergeAcrossFilesWithGapsAndLateParents() {
        val origin = create("annotation", "INK", stroke)
        val edit = event("annotation", 7, stroke) {
            put("action", "edit")
            putJsonObject("fields") { put("colorArgb", 42) }
        }
        val ink = ReadingData.merge(book, ProfileKind.INK, rows(edit), rows(origin))
        assertEquals(ink, ReadingData.merge(book, ProfileKind.INK, ink, rows(origin, edit)))
        val root = note("root", 3)
        val left = note("phone", 8, root.text("eventId"))
        val right = note("tablet", 2, root.text("eventId"), tablet)
        fun union(a: JsonArray, b: JsonArray) = ReadingData.merge(book, ProfileKind.NOTES, a, b)
        val branches = union(rows(right), rows(left))
        val pending = ReadingData.project(book, branches, rows(edit), empty)
        assertEquals(setOf(edit, left, right).map { it.text("eventId") }.toSet(), pending.pending)
        val notes = union(branches, rows(root))
        assertArrayEquals(notes.canonical(), union(rows(root, left), rows(right, root)).canonical())
        assertEquals(notes, union(rows(left), union(rows(root), rows(right))))
        assertEquals(notes, union(notes, notes))
        assertEquals(notes.sortedBy { it.jsonObject.text("eventId") }, notes.toList())
        val view = ReadingData.project(book, notes, ink, empty)
        assertTrue(view.pending.isEmpty() && view.quarantined.isEmpty())
        val item = view.items.getValue(stroke)
        assertEquals(42L, item.fields.long("colorArgb"))
        val heads = requireNotNull(item.notes)
        assertTrue(heads.conflict)
        assertEquals("tablet\n\nphone", heads.combined())
        val resolved = tablet.resolve(EventClock(now + 10, 0), 11, heads, "both")!!
        val merged = union(notes, rows(decode(resolved.row()).getValue("event").jsonObject))
        assertEquals("both", ReadingData.project(book, merged, ink, empty).notes.getValue(stroke).combined())
        assertEquals(4, merged.size)
    }

    @Test fun sparseTombstoneTiesAndStrictRevivalUseCompleteHistory() {
        val ink = rows(create("annotation", "INK", stroke), event("annotation", 5, stroke) {
            put("action", "delete")
            put("deletedAtMillis", now + 5)
        })
        val tied = note("tied", 5, writer = tablet)
        val later = note("new", 6, tied.text("eventId"), tablet)
        fun deleted(notes: JsonArray) = ReadingData.project(book, notes, ink, empty).items.getValue(stroke).deleted
        assertTrue(deleted(rows(tied)))
        assertFalse(deleted(rows(later, tied)))
    }

    @Test fun rejectDivergentIdsWrongKindsAndOtherGenerations() {
        val mark = create("highlight")
        val drawing = create("annotation", "INK", stroke)
        val text = create("annotation", "TEXT", sequence = 2)
        val highlight = create("annotation", "HIGHLIGHT", sequence = 6)
        val pin = create("bookmark", sequence = 4)
        val notes = rows(mark, text, highlight, pin)
        assertEquals(5, ReadingData.project(book, notes, rows(drawing), empty).items.size)
        fun reject(kind: ProfileKind, value: JsonObject) {
            assertThrows(IllegalArgumentException::class.java) { ReadingData.merge(book, kind, empty, rows(value)) }
        }
        reject(ProfileKind.INK, text)
        reject(ProfileKind.INK, mark)
        reject(ProfileKind.NOTES, drawing)
        reject(ProfileKind.NOTES, create("annotation"))
        reject(ProfileKind.NOTES, JsonObject(pin - "payload"))
        reject(ProfileKind.NOTES, JsonObject(pin + ("generationId" to JsonPrimitive(id()))))
        reject(ProfileKind.NOTES, JsonObject(pin + ("profileId" to JsonPrimitive(phone.device))))
        reject(ProfileKind.NOTES, JsonObject(pin + ("kind" to JsonPrimitive("unknown"))))
        reject(ProfileKind.VISIBILITY, mark)
        reject(ProfileKind.METADATA, drawing)
        val divergent = JsonObject(mark + ("sequence" to JsonPrimitive(17)))
        assertThrows(IllegalArgumentException::class.java) {
            ReadingData.merge(book, ProfileKind.NOTES, notes, rows(divergent))
        }
        val misfiled = event("annotation", 8, stroke) {
            put("action", "edit")
            putJsonObject("fields") { put("colorArgb", 17) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            ReadingData.project(book, rows(misfiled), rows(drawing), empty)
        }
    }

    @Test fun personalVisibilityNeverEntersSharedMetadata() {
        val record = EntryRecord.create(book, 14, "book.epub", "EPUB",
            buildJsonObject { put("title", "original"); put("language", "en") }, now)
        val override = event("metadata", 2) {
            put("origin", "user")
            putJsonObject("fields") { put("title", "edited") }
        }
        val recovery = event("metadata", 4) {
            put("origin", "reextracted")
            putJsonObject("fields") { put("title", "fallback"); put("language", "fr"); put("series", "one") }
        }
        val hidden = event("visibility", 6) { put("hidden", true) }
        val shown = event("visibility", 9) { put("hidden", false) }
        val edits = ReadingData.metadata(book, rows(recovery), rows(override))
        assertEquals(edits, ReadingData.metadata(book, rows(override), rows(recovery, override)))
        assertEquals(buildJsonObject {
            put("title", "edited"); put("language", "en"); put("series", "one")
        }, ReadingData.effectiveMetadata(record, edits))
        assertThrows(IllegalArgumentException::class.java) { ReadingData.metadata(book, edits, rows(hidden)) }
        assertThrows(IllegalArgumentException::class.java) { ReadingData.project(book, edits, empty, empty) }
        val personal = ReadingData.merge(book, ProfileKind.VISIBILITY, rows(shown), rows(hidden))
        val view = ReadingData.project(book, empty, empty, personal)
        assertEquals(false, view.hidden)
        assertTrue(view.metadata.isEmpty())
        assertNull(ReadingData.project(book, empty, empty, empty).hidden)
    }

    private fun slot(device: String, sequence: Long, time: Long, page: Int) = buildJsonObject {
        put("schema", 3); put("libraryId", book.libraryId)
        put("bookHash", book.bookHash); put("generationId", book.generationId)
        put("deviceId", device); put("sequence", sequence); put("updatedAtMillis", now + time)
        put("format", "EPUB")
        putJsonObject("locator") { put("page", page); put("cfi", "exact") }
    }

    @Test fun highestSequencePerDeviceThenTimeAndInstallationTieBreak() {
        val old = slot(phone.device, 3, 21, 1)
        val newest = slot(phone.device, 5, 10, 2)
        val other = slot(tablet.device, 2, 10, 3)
        fun merge(a: JsonArray, b: JsonArray) = ReadingData.merge(book, ProfileKind.PROGRESS, a, b)
        val slots = merge(rows(old, other), rows(newest))
        assertEquals(rows(newest, other), slots)
        assertEquals(slots, merge(rows(newest), rows(other, old)))
        assertEquals(slots, merge(slots, slots))
        assertEquals(other, ReadingData.current(book, slots))
        assertNull(ReadingData.current(book, empty))
        val still = slot(phone.device, 6, 14, 2)
        assertEquals(slots, ReadingData.movement(book, slots, still))
        assertEquals(rows(still, other), merge(slots, rows(still)))
        val moved = slot(phone.device, 6, 14, 4)
        assertEquals(moved, ReadingData.current(book, ReadingData.movement(book, slots, moved)))
    }

    @Test fun quarantineDivergentPositionsAndInvalidSlots() {
        val valid = slot(phone.device, 3, 10, 1)
        fun reject(value: JsonObject) {
            assertThrows(IllegalArgumentException::class.java) {
                ReadingData.merge(book, ProfileKind.PROGRESS, rows(valid), rows(value))
            }
        }
        reject(slot(phone.device, 3, 10, 2))
        reject(slot(phone.device, 0, 10, 2))
        reject(slot(id(), 4, 10, 2))
        reject(JsonObject(valid - "locator"))
        reject(JsonObject(valid + ("generationId" to JsonPrimitive(id()))))
        reject(JsonObject(valid + ("fraction" to JsonPrimitive("1.2"))))
        reject(JsonObject(valid + ("extra" to JsonNull)))
        reject(JsonObject(valid + ("locator" to buildJsonObject { put("cfi", "x".repeat(16384)) })))
    }
}
