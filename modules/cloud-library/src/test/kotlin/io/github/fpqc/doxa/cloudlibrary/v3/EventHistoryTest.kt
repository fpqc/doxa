package io.github.fpqc.doxa.cloudlibrary.v3

import kotlinx.serialization.json.*
import kotlin.random.Random
import kotlin.uuid.Uuid
import org.junit.Assert.*
import org.junit.Test

class EventHistoryTest {
    private val time = 1_800_000_000_000L
    private val book = BookGeneration(Uuid.random().toString(), "f".repeat(64), id())
    private val item = id()
    private val a = EventWriter(book, "00000000-0000-4000-8000-000000000001", true)
    private val b = EventWriter(book, "00000000-0000-4000-8000-000000000002", true)
    private var seq = 0L
    private fun id() = Uuid.generateV7().toString()
    private fun clock(delta: Long) = EventClock(time + delta, 0)
    private fun event(kind: String, t: Long, body: JsonObjectBuilder.() -> Unit) =
        a.draft(clock(t), ++seq, kind, item, time, buildJsonObject(body))!!
    private fun change(t: Long, color: Int, writer: EventWriter = a, key: String = id(),
                       target: String = item, create: Boolean = false, created: Long = time) =
        writer.draft(clock(t), ++seq, "highlight", target, created, buildJsonObject {
            put("action", if (create) "create" else "edit")
            putJsonObject("fields") {
                if (create) putJsonObject("locator") { put("cfi","exact"); put("offset", 77) }
                put("color", color)
            }
        }, key)!!
    private val create = change(0, 1, create = true)
    private fun note(text: String?, at: Long, parents: List<String> = emptyList(),
                     key: String = id(), target: String = item) =
        b.draft(clock(at), ++seq, "note", target, time, buildJsonObject {
            put("versionId", key)
            put("text", text?.let(::JsonPrimitive) ?: JsonNull)
            putJsonArray("supersedes") { parents.sorted().forEach { add(it) } }
        }, key)!!
    private fun history(vararg e: LibraryEvent) = EventHistory(book, e.toList())
    private fun projection(vararg e: LibraryEvent) = history(create, *e).project()
    private fun tombstone(at: Long) = a.delete(clock(at), ++seq, projection().items.getValue(item))!!

    private fun laws(input: List<LibraryEvent>) {
        val expected = EventHistory(book, input)
        val result = expected.project()
        val rng = Random(73)
        repeat(20) {
            val partitions = List(3) { mutableListOf<LibraryEvent>() }
            input.shuffled(rng).forEach { partitions[rng.nextInt(3)].add(LibraryEvent.read(it.row())) }
            val (x,y,z) = partitions.map { EventHistory(book, it) }
            val left = x.merge(y).merge(z)
            val right = x.merge(y.merge(z))
            assertEquals(expected.facts, left.facts)
            assertEquals(expected.facts, right.facts)
            assertEquals(result, right.project())
            assertEquals(result, left.merge(left).project())
            assertEquals(result, z.merge(y).merge(x).project())
        }
    }

    @Test fun generatedConflictMatrix() {
        val locator = event("highlight", 2) {
            put("action","edit")
            putJsonObject("fields") { putJsonObject("locator") { put("offset", 99) } }
        }
        val values = listOf(change(1,2), change(1,3,b), locator, tombstone(1), tombstone(2),
            change(3,4), note("one",1), note(null,2))
        for (x in values) for (y in values) {
            assertEquals(projection(x,y), projection(y,x))
            assertEquals(projection(x,y), projection(x,y,y,x))
        }
        laws(values + create)
        assertEquals(3L, projection(values[0],values[1]).items.getValue(item).fields.long("color"))
        assertEquals(setOf("offset"), projection(locator).items.getValue(item).fields.getValue("locator").jsonObject.keys)
        for (delta in 1L..3L) {
            val winner = projection(tombstone(2), change(delta,5)).items.getValue(item)
            assertEquals(delta <= 2, winner.deleted)
            assertEquals(77L, winner.fields.getValue("locator").jsonObject.long("offset"))
        }
        assertEquals(2, projection(change(1,5,target=id(),create=true)).items.size)
        assertEquals(setOf(item), projection(change(2,4,created=time+1)).quarantined)
        assertEquals(setOf(item), projection(change(0,4,create=true)).quarantined)
        val duplicate = change(2,5,key=create.id)
        assertEquals(setOf(item), projection(duplicate).quarantined)
        laws(listOf(create,duplicate,locator))
    }

    @Test fun causalBranchesResolutionAndStaleDialog() {
        val root = note("root", 100)
        val left = note("left", 10, listOf(root.id))
        val right = note("right", 20, listOf(root.id))
        val late = note("late", 30, listOf(root.id))
        val shown = projection(right,left,root).notes.getValue(item)
        assertTrue(shown.conflict)
        assertEquals("left\n\nright", shown.combined())
        val keep = a.resolve(clock(3), ++seq, shown, shown.keep(left.id))!!
        assertEquals(setOf(left.id,right.id), keep.supersedes.toSet())
        val log = history(create,root,right,left,late,keep)
        assertEquals(listOf("left","late"), log.project().notes.getValue(item).versions.map { it.noteText })
        val clear = a.resolve(clock(2), ++seq, log.project().notes.getValue(item), null)!!
        val final = log.merge(history(clear))
        assertNull(final.project().notes.getValue(item).versions.single().noteText)
        assertFalse(final.project().items.getValue(item).deleted)
        assertEquals(7, final.facts.size)
        assertTrue(projection(root,left,right,keep,late,clear,tombstone(101)).items.getValue(item).deleted)
        laws(final.facts.toList())
    }

    @Test fun incompleteInvalidAndCyclicGraphs() {
        val missing = id()
        val child = note("waiting", 3, listOf(missing))
        val grandchild = note("waiting too", 4, listOf(child.id))
        assertEquals(setOf(child.id,grandchild.id), projection(child,grandchild).pending)
        assertEquals(grandchild, projection(child,grandchild,note("parent",8,key=missing)).notes.getValue(item).versions.single())
        val cycle = note("loop", 6, listOf(child.id), missing)
        assertEquals(setOf(item), projection(child,cycle).quarantined)
        val foreign = note("other",2,key=missing,target=id())
        assertTrue(item in projection(child,foreign).quarantined)
        assertTrue(item in projection(note("invalid",1,listOf(create.id))).quarantined)
        laws(listOf(child,cycle,grandchild))
    }

    @Test fun metadataPrecedenceAndExplicitClear() {
        fun meta(origin: String, t: Long, value: String?) = event("metadata",t) {
            put("origin", origin)
            putJsonObject("fields") { put("title",value?.let(::JsonPrimitive) ?: JsonNull) }
        }
        val valid = buildJsonObject { put("title","original"); put("language","en") }
        val recovered = meta("reextracted", 40, "fixed")
        assertEquals("fixed", history(recovered).project().metadata.text("title"))
        assertEquals(valid, history(recovered).project(valid).metadata)
        val override = meta("user",2,"override")
        val cleared = meta("user",3,null)
        assertEquals("override", history(override,recovered).project(valid).metadata.text("title"))
        val result = history(override,recovered,cleared).project(valid).metadata
        assertEquals(JsonNull,result["title"])
        assertEquals("en",result.text("language"))
        laws(listOf(override,recovered,cleared))
    }

    @Test fun clampOnceNoRetimingAndReadOnlyDrafts() {
        assertNull(EventClock(1,0).accepted())
        assertNull(EventClock(time-300001,0,lastSane=time).accepted())
        val skewed = EventClock(time+900000,101,ClockSample(time,100))
        assertTrue(skewed.suspect)
        assertEquals(time+1,skewed.accepted())
        assertNull(EventClock(time,1,ClockSample(time,2)).accepted())
        assertNull(EventClock(time,1).accepted(time+1))
        val payload = buildJsonObject { put("hidden", true) }
        val row = a.draft(skewed, ++seq, "visibility", item, time, payload)!!
        assertEquals(time+1,LibraryEvent.read(row.row()).updated)
        assertNull(EventWriter(book,b.device,false).draft(clock(1),1,"visibility",item,time,payload))
        val other = EventHistory(book.copy(generationId = id()))
        assertThrows(IllegalArgumentException::class.java) { other.merge(history(row)) }
        val future = change(1_000_000_000,7)
        assertEquals(future.updated,LibraryEvent.read(future.row()).updated)
        val altered = row.row().decodeToString().replace("true","false").encodeToByteArray()
        assertThrows(IllegalArgumentException::class.java) { LibraryEvent.read(altered) }
    }

    @Test fun rejectInvalidPayloadsAndIsolateConflicts() {
        assertThrows(IllegalArgumentException::class.java) {
            event("highlight", 1) { put("action","edit"); putJsonObject("fields") {} }
        }
        val rejected = change(1,5,key=create.id,target=id(),create=true)
        val good = change(1,6,target=id(),create=true)
        val result = projection(rejected,good)
        assertEquals(setOf(item,rejected.item), result.quarantined)
        assertEquals(setOf(good.item), result.items.keys)
        val hidden = event("visibility",1) { put("hidden",true) }
        val visible = event("visibility",2) { put("hidden",false) }
        val source = a.draft(clock(3),++seq,"provenance",id(),time,
            buildJsonObject { put("kind","opds"); put("id","entry") })!!
        val view = history(source,visible,hidden).project()
        assertEquals(false,view.hidden)
        assertEquals("entry",view.provenance!!.text("id"))
        laws(listOf(source,visible,hidden))
    }

    @Test fun independentNoteClearAndConcurrentDelete() {
        val root = note(" keep whitespace ",1)
        val clear = note(null,2,listOf(root.id))
        val other = note("other",2,listOf(root.id))
        val delete = tombstone(2)
        val projected = projection(root,clear,other,delete)
        assertTrue(projected.items.getValue(item).deleted)
        assertTrue(projected.notes.getValue(item).conflict)
        val revival = note("revive",3,listOf(clear.id,other.id))
        val restored = projection(root,clear,other,delete,revival).items.getValue(item)
        assertFalse(restored.deleted)
        assertEquals("revive",restored.notes!!.versions.single().noteText)
        assertEquals(" keep whitespace ",LibraryEvent.read(root.row()).noteText)
        laws(listOf(create,root,other,clear,delete,revival))
    }
}
