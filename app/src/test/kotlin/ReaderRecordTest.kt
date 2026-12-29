package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerDevice
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerStatus
import io.github.fpqc.doxa.cloudlibrary.v4.ReaderAssignment
import io.github.fpqc.doxa.cloudlibrary.v4.ReaderDevice
import io.github.fpqc.doxa.cloudlibrary.v4.ReaderRequest
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ReaderRecordTest {
    private fun id() = UUID.randomUUID().toString()
    private fun request(): ReaderRequest {
        val pair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        return ReaderRequest(Base64.getEncoder().encodeToString(publicBlob(pair.public)), "Tablet")
    }

    private fun approved(request: ReaderRequest) = ReaderDevice(
        Binding("books.example", 22, "reader", "SHA256:" + "A".repeat(43), "/books", id()),
        id(), "1-2", id(), "friend", request.publicData
    )

    @Test fun publicRecordSurvivesRestartWithoutStoringAKeyHandleOrAnAlias() {
        val waiting = ReaderRecord(request(), keyId = id())
        val assigned = waiting.bind(approved(waiting.request))
        for (record in listOf(waiting, assigned, assigned.copy(verified = true))) {
            val encoded = Json.encodeToString(record)
            val fields = Json.parseToJsonElement(encoded).jsonObject
            assertTrue(fields.keys.all { it in setOf("request", "device", "verified", "keyId") })
            assertEquals(setOf("label", "publicData"), fields.getValue("request").jsonObject.keys)
            val restored = Json.decodeFromString<ReaderRecord>(encoded)
            assertEquals(record, restored)
            assertEquals("doxa.reader.v4." + waiting.keyId, restored.alias)
        }
        val device = requireNotNull(assigned.device)
        assertEquals(assigned, assigned.bind(device))
        assertNotEquals(ownerAlias(device.binding, device.profileId, device.rootId, device.grantId), assigned.alias)
        assertThrows(SetupFailure::class.java) { assigned.bind(device.copy(role = "manager")) }
        assertThrows(SetupFailure::class.java) { assigned.bind(device.copy(profileId = id())) }
        assertThrows(SetupFailure::class.java) { assigned.bind(device.copy(binding = device.binding.copy(port = 2222))) }
    }

    @Test fun livePermissionChangeKeepsTheGrantAndRejectsForeignOrRegressedEvidence() {
        val input = request()
        val first = approved(input)
        val record = ReaderRecord(input, first, verified = true, keyId = id())
        val new = first.copy(role = "guest", accessRevision = 3)
        val refreshed = record.refreshed(new)
        assertTrue(refreshed.verified)
        assertEquals(record.alias, refreshed.alias)
        assertEquals(record.device?.linkIdentity(), refreshed.device?.linkIdentity())
        assertSame(refreshed, refreshed.refreshed(new))
        for (invalid in listOf(first, new.copy(role = "manager"), new.copy(grantId = id(), accessRevision = 4),
            new.copy(profileId = id(), accessRevision = 4), new.copy(binding = first.binding.copy(port = 23), accessRevision = 4))) {
            assertThrows(SetupFailure::class.java) { refreshed.refreshed(invalid) }
        }
    }

    @Test fun pendingApprovalKeepsBothIdsAndCannotShowADifferentGrantAfterRestart() {
        val req = request()
        val sample = approved(req)
        val owner = OwnerDevice(sample.binding, id(), sample.rootId, id(), request().publicData)
        val status = OwnerStatus(owner.binding, owner.profileId, owner.rootId, 6, true)
        val plan = ReaderAssignment.create(status, req, "friend", "Alice")
        assertEquals("Tablet", plan.request.label)
        assertEquals("Alice", plan.displayName)
        val pending = ReaderApproval(plan)
        assertEquals(pending, Json.decodeFromString<ReaderApproval>(Json.encodeToString(pending)))
        assertTrue(pending.belongsTo(owner))
        assertFalse(pending.belongsTo(owner.copy(profileId = id())))
        val result = sample.copy(profileId = plan.profileId, grantId = plan.grantId)
        val ready = pending.copy(result = result)
        assertEquals(ready, Json.decodeFromString<ReaderApproval>(Json.encodeToString(ready)))
        assertThrows(IllegalArgumentException::class.java) { pending.copy(result = result.copy(role = "manager")) }
        assertThrows(IllegalArgumentException::class.java) { pending.copy(result = result.copy(grantId = id())) }
    }

    @Test fun invalidStoredIdsUnboundVerificationAndMismatchedPublicKeysFailClosed() {
        val before = ReaderRecord(request(), keyId = id())
        assertThrows(IllegalArgumentException::class.java) { before.copy(verified = true) }
        for (invalid in listOf("", "doxa.owner.v4." + id(), "0-0-0-0-0", "00000000-0000-7000-8000-000000000000"))
            assertThrows(IllegalArgumentException::class.java) { before.copy(keyId = invalid) }
        val other = approved(request())
        assertThrows(SetupFailure::class.java) { before.bind(other) }
        val raw = Json.encodeToJsonElement(before).jsonObject
        val forged = JsonObject(raw + ("device" to Json.encodeToJsonElement(other)))
        assertTrue(runCatching { Json.decodeFromJsonElement<ReaderRecord>(forged) }.isFailure)
    }
}
