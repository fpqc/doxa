package io.github.fpqc.doxa.cloudlibrary.v4

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class InvitationHistoryTest {
    private val profile = UUID.randomUUID().toString()
    private val device = UUID.randomUUID().toString()
    private val recipient = UUID.randomUUID().toString()
    private fun recent(issuer: String, who: String, count: Int = 1, root: String = "1-1") =
        invitationHistory(buildJsonObject {
            put("issuerId", issuer)
            put("libraryId", "library")
            put("rootId", root)
            putJsonArray("entries") {
                repeat(count) {
                    addJsonObject {
                        put("invitationId", device)
                        put("createdAtMillis", 1)
                        put("expiresAtMillis", 600001)
                        put("profileId", who)
                        put("displayName", "Alice")
                        put("state", "confirmed")
                        put("grantId", profile)
                        put("role", "friend")
                    }
                }
            }
        }, "library", "1-1", issuer, profile)

    @Test fun scopedToIssuerAndLibrary() {
        assertEquals("Alice", recent("admin", recipient).single().displayName)
        assertFalse(recent(device, profile).single().open)
        assertTrue(runCatching { recent(device, recipient) }.isFailure)
        assertTrue(runCatching { recent("admin", profile) }.isFailure)
        assertTrue(runCatching { recent(device, profile, 2) }.isFailure)
        assertTrue(runCatching { recent(device, profile, 51) }.isFailure)
        assertTrue(runCatching { recent(device, profile, root = "2-2") }.isFailure)
    }
}
