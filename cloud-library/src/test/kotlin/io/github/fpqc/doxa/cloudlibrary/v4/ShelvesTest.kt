package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.BookGeneration
import io.github.fpqc.doxa.cloudlibrary.v3.EventClock
import io.github.fpqc.doxa.cloudlibrary.v3.canonical
import io.github.fpqc.doxa.cloudlibrary.v3.text
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ShelvesTest {
    private val library = "10000000-0000-4000-8000-000000000001"
    private val phone = "20000000-0000-4000-8000-000000000001"
    private val tablet = "20000000-0000-4000-8000-000000000002"
    private val desktop = "20000000-0000-4000-8000-000000000003"
    private val shelf = "30000000-0000-7000-8000-000000000001"
    private val second = "30000000-0000-7000-8000-000000000002"
    private val book = BookGeneration(library, "a".repeat(64), "40000000-0000-7000-8000-000000000001")
    private val live = setOf(book)
    private val empty = JsonArray(emptyList())
    private var sequence = 0L

    private fun event(
        change: Shelves.Change, at: Long, device: String = phone, id: String = shelf,
        available: Set<BookGeneration> = live
    ) = requireNotNull(Shelves.draft(library, device, ++sequence, EventClock(1800000000000L + at, 0),
        id, change, available))

    private fun rows(vararg events: JsonObject) = JsonArray(events.toList())
    private fun merge(a: JsonArray, b: JsonArray) = Shelves.merge(library, a, b)

    @Test fun threeOfflineWritersConvergeInEveryOrderEvenAfterRetries() {
        val create = event(Shelves.Create("History", 7), 1)
        val a = rows(create, event(Shelves.Rename("Books"), 3), event(Shelves.Add(book), 4))
        val b = rows(event(Shelves.Rename("  Essays  "), 3, tablet), create, event(Shelves.Move(-1), 2, tablet))
        val c = rows(event(Shelves.Remove(book), 4, desktop), event(Shelves.Create("News", -1), 2, desktop, second))
        val expected = merge(merge(a, b), c)
        assertEquals(7, expected.size)
        val ids = expected.map { it.jsonObject.text("eventId") }
        assertEquals(ids.sorted(), ids)
        assertEquals(listOf(Shelves.Shelf(shelf, "Essays", -1, emptySet()),
            Shelves.Shelf(second, "News", -1, emptySet())), Shelves.project(library, expected, live))
        val batches = listOf(a, b, c)
        for (first in batches) for (last in batches) {
            if (first === last) continue
            val middle = batches.single { it !== first && it !== last }
            val merged = merge(first, merge(middle, last))
            assertArrayEquals(expected.canonical(), merged.canonical())
            assertEquals(merged, merge(merge(first, middle), last))
            assertEquals(merged, merge(merged, merged))
            assertEquals(merged, merge(JsonArray(merged.reversed()), first))
        }
    }

    @Test fun onlyStrictlyLaterAddsWinAndDeliberateReaddNeedsFreshMembership() {
        val restored = book.copy(generationId = "40000000-0000-7000-8000-000000000002")
        val nowLive = setOf(restored)
        val edits = rows(event(Shelves.Create("History", 1), 0), event(Shelves.Remove(book), 2),
            event(Shelves.Add(book), 2, tablet), event(Shelves.Add(book), 1, desktop))
        assertTrue(Shelves.project(library, edits, live).single().members.isEmpty())
        val added = merge(edits, rows(event(Shelves.Add(book), 3)))
        assertEquals(live, Shelves.project(library, added, live).single().members)
        assertTrue(Shelves.project(library, added, nowLive).single().members.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { event(Shelves.Add(book), 4, available = nowLive) }
        assertThrows(IllegalArgumentException::class.java) { event(Shelves.Remove(book), 5, available = nowLive) }
        val fresh = rows(event(Shelves.Add(restored), 4, available = nowLive))
        val staleRemove = rows(event(Shelves.Remove(book), 5, desktop))
        val merged = merge(fresh, merge(staleRemove, added))
        assertEquals(nowLive, Shelves.project(library, merged, nowLive).single().members)
    }

    @Test fun shelfTombstoneSurvivesLateEditsAndRecreationWithAnotherId() {
        val late = rows(event(Shelves.Rename("Biographies"), 4, tablet), event(Shelves.Add(book), 5, tablet))
        assertTrue(Shelves.project(library, late, live).isEmpty())
        val deleted = rows(event(Shelves.Delete, 3), event(Shelves.Create("History", 0), 1))
        val recreated = rows(event(Shelves.Create("History", 1), 6, id = second))
        val merged = merge(merge(deleted, recreated), late)
        assertEquals(5, merged.size)
        assertEquals(listOf(Shelves.Shelf(second, "History", 1, emptySet())), Shelves.project(library, merged, live))
        assertThrows(IllegalArgumentException::class.java) {
            merge(deleted, rows(event(Shelves.Create("History", 1), 6)))
        }
    }

    @Test fun rejectDivergentIdsBadBindingsAndUntypedFields() {
        val create = event(Shelves.Create("History", 1), 1)
        val add = event(Shelves.Add(book), 2)
        val changed = JsonObject(create + ("name" to JsonPrimitive("Fiction")))
        assertThrows(IllegalArgumentException::class.java) { merge(rows(create), rows(changed)) }
        assertThrows(IllegalArgumentException::class.java) { merge(rows(changed), rows(create)) }
        val invalid = listOf(
            JsonObject(create - "order"), JsonObject(add + ("name" to JsonPrimitive("extra"))),
            JsonObject(add + ("bookHash" to JsonPrimitive("bad"))), JsonObject(add + ("generationId" to JsonPrimitive(phone)))
        ) + listOf(
            "sequence" to JsonPrimitive(0), "sequence" to JsonPrimitive("1"),
            "acceptedAtMillis" to JsonPrimitive(-1), "eventId" to JsonPrimitive(phone),
            "deviceId" to JsonPrimitive(shelf), "shelfId" to JsonPrimitive(phone),
            "action" to JsonPrimitive("save"), "name" to JsonPrimitive("   "),
            "order" to JsonPrimitive(1.25), "order" to JsonPrimitive(9007199254740992L)
        ).map { JsonObject(create + it) }
        for (bad in invalid) assertThrows(IllegalArgumentException::class.java) { merge(empty, rows(bad)) }
        val foreign = book.copy(libraryId = desktop)
        assertThrows(IllegalArgumentException::class.java) { event(Shelves.Add(foreign), 4, available = setOf(foreign)) }
        assertThrows(IllegalArgumentException::class.java) { Shelves.project(library, empty, setOf(foreign)) }
        assertNull(Shelves.draft(library, phone, 1, EventClock(0, 0), shelf, Shelves.Delete))
    }
}
