package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.BookGeneration
import io.github.fpqc.doxa.data.ShelfEntity
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import kotlin.uuid.Uuid

class CloudShelvesTest {
    private val live = BookGeneration(UUID.randomUUID().toString(), "1".repeat(64), Uuid.generateV7().toString())
    private val id = UUID.randomUUID().toString()
    private val shelf = ShelfEntity(id, "Reading", createdAt = 50L, updatedAt = 60L)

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
}
