package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.BookGeneration
import io.github.fpqc.doxa.cloudlibrary.v3.EntryRecord
import io.github.fpqc.doxa.cloudlibrary.v3.Inventory
import kotlinx.serialization.json.JsonObject
import io.github.fpqc.doxa.data.ShelfEntity
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import kotlin.uuid.Uuid

class CloudShelvesTest {
    private val live = BookGeneration(UUID.randomUUID().toString(), "1".repeat(64), Uuid.generateV7().toString())
    private val id = UUID.randomUUID().toString()
    private val shelf = ShelfEntity(id, "Reading", createdAt = 50L, updatedAt = 60L)

    @Test fun reconnectAfterForgettingOnlyPrunesConfirmedRetiredGenerations() {
        val old = AppliedShelf(Uuid.generateV7().toString(), "Reading", 7L, setOf(live))
        val saved = listOf(old, old.copy(id = Uuid.generateV7().toString()))
        val hash = live.bookHash
        val gone = Inventory(live.libraryId, 4, emptyMap(), emptyMap(), setOf(hash), 10, projected = true)
        fun ids(data: Inventory, active: Set<String> = emptySet(), owner: String? = "local") =
            data.retiredShelfIds(saved, active) { assertEquals(live, it); owner }
        fun current(scope: BookGeneration) = gone.copy(books = mapOf(hash to
            EntryRecord.create(scope, 10, "book.epub", "EPUB", JsonObject(emptyMap()), 0, predecessor = "2".repeat(64))))
        assertEquals(mapOf(live to "local"), ids(gone))
        assertEquals(mapOf(live to "local"), ids(current(live.copy(generationId = Uuid.generateV7().toString()))))
        assertTrue(ids(current(live)).isEmpty())
        assertTrue(ids(gone.copy(retired = emptySet())).isEmpty())
        assertTrue(ids(gone.copy(problems = mapOf(hash to "damaged"))).isEmpty())
        assertTrue(ids(gone.copy(library = UUID.randomUUID().toString())).isEmpty())
        assertTrue(ids(gone.copy(revision = 3)).isEmpty())
        assertTrue(ids(gone, owner = null).isEmpty())
        assertTrue(ids(gone, active = setOf("local")).isEmpty())
    }

    @Test fun roleChangeAfterDeletionDoesNotDuplicateShelfOrCarryMembershipToNewGeneration() {
        val hash = live.bookHash
        val next = live.copy(generationId = Uuid.generateV7().toString())
        val book = EntryRecord.create(next, 10, "book.epub", "EPUB", JsonObject(emptyMap()), 0,
            predecessor = "2".repeat(64))
        val data = Inventory(live.libraryId, 6, mapOf(hash to book), emptyMap(), setOf(hash), 10, projected = true)
        val previous = AppliedShelf(Uuid.generateV7().toString(), "Reading", 7L, setOf(live))
        val prior = mapOf(id to previous)
        val local = ShelfInput(mapOf(id to shelf), mapOf(id to setOf("private")), mapOf("new" to next))
        fun aliases(inventory: Inventory, owned: String?): Map<String, String> {
            val retired = inventory.retiredShelfIds(prior.values, local.books.keys) { owned }
            return local.reusableIds(prior, "friendKey", emptySet(), retired.keys) { "friendKey" }
        }
        assertEquals(mapOf(previous.id to id), aliases(data, "old"))
        assertTrue(aliases(data, "new").isEmpty())
        assertTrue(aliases(data, null).isEmpty())
        assertTrue(aliases(data.copy(retired = emptySet()), "old").isEmpty())
        assertTrue(aliases(data.copy(projected = false), "old").isEmpty())
        assertTrue(aliases(data.copy(problems = mapOf("other" to "unknown")), "old").isEmpty())
    }

    @Test fun profileClaimsExcludeSmartAndUnrelatedShelvesAndLocalOnlyMemberships() {
        val sibling = shelf.copy(id = "other", name = "Reading")
        val smart = shelf.copy(id = "smart", isSmart = true)
        val deleted = shelf.copy(id = "deleted", isDeleted = true)
        val input = ShelfInput(listOf(shelf, sibling, smart, deleted).associateBy { it.id },
            mapOf(id to setOf("cloud", "local", "other-profile")), mapOf("cloud" to live))
        val cloudId = Uuid.generateV7().toString()
        val result = input.localChanges(emptyMap(), accepts = { it != sibling.id }) { cloudId }
        assertEquals(mapOf(id to AppliedShelf(cloudId, "Reading", 50L, setOf(live))), result)
    }

    @Test fun renameAndRemoveRetainTheAssignedUuidAndRemoteOrder() {
        val bound = AppliedShelf(Uuid.generateV7().toString(), "Reading", 7L, setOf(live))
        val input = ShelfInput(mapOf(id to shelf.copy(name = "Finished")), mapOf(id to setOf("local")),
            mapOf("cloud" to live))
        val applied = input.localChanges(mapOf(id to bound), accepts = { false }) { error("Unexpected new ID") }
        assertEquals(bound.copy(name = "Finished", members = emptySet()), applied[id])
    }

    @Test fun onlyOneCleanPriorPersonalReaderCheckpointIsEligible() {
        val keys = mapOf("friendKey" to "friend", "managerKey" to "manager", "guestKey" to "guest")
        fun select(role: String?, old: String, pending: Boolean = false) =
            previousShelfKey(role, keys, { it == old }, { pending })
        assertEquals("friendKey", select("manager", "friendKey"))
        assertEquals("managerKey", select("friend", "managerKey"))
        assertNull(select("manager", "friendKey", pending = true))
        assertNull(select("guest", "managerKey"))
        assertNull(select("friend", "guestKey"))
        assertNull(select(null, "managerKey"))
        assertNull(select("friend", "another-grant"))
        assertNull(previousShelfKey("manager", keys, { true }, { false }))
    }

    @Test fun claimOrGeneratedRoomIdCanFollowTheSameUuidAcrossBothRoleChanges() {
        val cloudId = Uuid.generateV7().toString()
        val generated = "profile-friendKey-$cloudId"
        val applied = AppliedShelf(cloudId, "Reading", 7L, setOf(live))
        for (room in listOf(id, generated)) {
            val input = ShelfInput(mapOf(room to shelf.copy(id = room)), mapOf(room to setOf("cloud","private")),
                mapOf("cloud" to live))
            val prior = mapOf(room to applied)
            val first = input.reusableIds(prior, "friendKey", emptySet()) { if (room == id) "friendKey" else null }
            assertEquals(mapOf(cloudId to room), first)
            val second = input.reusableIds(prior, "managerKey", emptySet()) { "managerKey" }
            assertEquals(first, second)
            assertTrue(input.reusableIds(prior, "friendKey", emptySet()) { "other-grant" }.isEmpty())
        }
    }

    @Test fun staleOrLocallyChangedRowsStayIndependentEvenWithMatchingNames() {
        val applied = AppliedShelf(Uuid.generateV7().toString(), "Reading", 7L, setOf(live))
        val prior = mapOf(id to applied)
        val input = ShelfInput(mapOf(id to shelf), mapOf(id to setOf("cloud")), mapOf("cloud" to live))
        for (changed in listOf(input.copy(rows = emptyMap()), input.copy(members = emptyMap()),
            input.copy(books = emptyMap()), input.copy(rows = mapOf(id to shelf.copy(name = "Local edit"))),
            input.copy(rows = mapOf(id to shelf.copy(isDeleted = true))),
            input.copy(rows = mapOf(id to shelf.copy(isSmart = true))))) {
            assertTrue(changed.reusableIds(prior, "old", emptySet()) { "old" }.isEmpty())
        }
        assertTrue(input.reusableIds(prior, "old", setOf(id)) { "old" }.isEmpty())
        assertTrue(input.reusableIds(prior + ("duplicate" to applied), "old", emptySet()) { "old" }.isEmpty())
        assertTrue(input.reusableIds(prior, "old", emptySet()) { null }.isEmpty())
    }
}
