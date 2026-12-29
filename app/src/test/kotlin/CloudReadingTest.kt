package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.shared.AnnotationIdentity
import io.github.fpqc.doxa.shared.ReaderItemFields
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import kotlin.uuid.Uuid

class CloudReadingTest {
    @Test fun oneFileWarningDoesNotStrandLaterBooksOrShelves() = kotlinx.coroutines.runBlocking<Unit> {
        val calls = mutableListOf<String>()
        val warning = refreshReadingFiles(sequenceOf("one", "two"), { id, report ->
            calls.add(id)
            if (id == "one") report("one · damaged notes")
        }) { calls.add("shelves") }
        assertEquals("one · damaged notes", warning)
        assertEquals(listOf("one", "two", "shelves"), calls)
        calls.clear()
        val failure = runCatching {
            refreshReadingFiles(sequenceOf("one", "two"), { id, _ ->
                calls.add(id)
                throw CloudConnectionLost()
            }) { calls.add("shelves") }
        }
        assertTrue(failure.exceptionOrNull() is CloudConnectionLost)
        assertEquals(listOf("one"), calls)
    }

    private val book = BookGeneration(UUID.randomUUID().toString(), "a".repeat(64), id())
    private val device = UUID.randomUUID().toString()
    private val writer = EventWriter(book, device, true)
    private val item = id()
    private val time = 1_700_000_000_000L
    private val identity = AnnotationIdentity(item, time, time, device, device, id())
    private val fields = buildJsonObject {
        put("kind", "HIGHLIGHT")
        putJsonObject("locator") { put("pageIndex", 5) }
    }

    private fun id() = Uuid.generateV7().toString()
    private fun annotation(seq: Long, values: JsonObject) =
        writer.draft(EventClock(time + seq, 0), seq, "annotation", item, time, buildJsonObject {
            put("action", if (seq == 1L) "create" else "edit")
            put("fields", values)
        })!!

    private fun note(seq: Long, text: String, parent: LibraryEvent? = null): LibraryEvent {
        val event = id()
        return writer.draft(EventClock(time + seq, 0), seq, "note", item, time, buildJsonObject {
            put("versionId", event)
            put("text", text)
            putJsonArray("supersedes") { if (parent != null) add(parent.id) }
        }, event)!!
    }

    @Test fun deletingFinalPdfCommentClearsTheThreadOnPeersWithoutRepeatingTheEdit() {
        val original = JsonObject(fields + ("thread" to buildJsonArray {
            addJsonObject { put("id", "1"); put("contents", "Comment") }
        }))
        val mark = Mark(ReaderItemFields("annotation", identity, fields))
        val edit = mark.changedFields(original)
        assertEquals(buildJsonObject { putJsonArray("thread") {} }, edit)
        val peer = EventHistory(book, listOf(annotation(1, original), annotation(2, edit)))
            .project().items.getValue(item)
        assertEquals(JsonArray(emptyList()), peer.fields["thread"])
        assertEquals(fields, peer.renderedFields())
        assertTrue(mark.changedFields(peer.fields).isEmpty())
        assertTrue(mark.changedFields(fields).isEmpty())
    }

    @Test fun aFreshRoleCheckpointRetainsCausalityWithoutRepostingAnUnchangedNote() {
        val create = annotation(1, fields)
        val first = note(2, "Before")
        val next = note(3, "Peer edit", first)
        val known = EventHistory(book, listOf(create, first, next)).project().items.getValue(item)
        val versions = listOf(first, next).associateBy { it.id }
        val stamp = identity.copy(noteHeads = listOf(first.id))
        val mark = Mark(ReaderItemFields("annotation", stamp, fields), "Before")
        assertNull(mark.noteParents(null, known, versions::get))
        assertEquals(listOf(first.id), mark.copy(note = "Local edit").noteParents(null, known, versions::get))
        assertEquals(listOf(first.id), mark.copy(note = null).noteParents(null, known, versions::get))
        val noHeads = Mark(ReaderItemFields("annotation", identity, fields), "Peer edit")
        assertNull(noHeads.noteParents(null, known, versions::get))
        assertEquals(emptyList<String>(), noHeads.copy(note = "Local").noteParents(null, known, versions::get))
        assertEquals(listOf(next.id), mark.noteParents(known, known, versions::get))
    }

    @Test fun positionsBreakEqualTimeTiesByHighestPeerDeviceRegardlessOfInputOrder() {
        fun slot(id: String, at: Long) = buildJsonObject {
            put("deviceId", id)
            put("updatedAtMillis", at)
        }
        val own = slot(device, 20)
        val winner = slot("b", 10)
        val slots = listOf(own, slot("a", 10), winner, slot("c", 9))
        assertEquals(winner, newestPeerPosition(slots, device))
        assertEquals(winner, newestPeerPosition(slots.reversed(), device))
        assertNull(newestPeerPosition(listOf(own), device))
    }
}
