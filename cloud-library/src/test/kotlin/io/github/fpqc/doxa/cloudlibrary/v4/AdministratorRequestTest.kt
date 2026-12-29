package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.SshSigner
import io.github.fpqc.doxa.cloudlibrary.v3.*
import java.nio.ByteBuffer
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.json.*
import org.apache.sshd.common.config.keys.PublicKeyEntry
import org.junit.Assert.*
import org.junit.Test

private fun keyPair() = KeyPairGenerator.getInstance("EC").apply {
    initialize(ECGenParameterSpec("secp256r1"))
}.generateKeyPair()

internal fun administratorPhone(
    binding: Binding, profileId: String, rootId: String, grantId: String = UUID.randomUUID().toString(),
): OwnerEnrollment {
    val pair = keyPair()
    val key = PublicKeyEntry.toString(pair.public).substringAfter(' ')
    val device = OwnerDevice(binding, profileId, rootId, grantId, key)
    return OwnerEnrollment(device, SshSigner(pair.private, Base64.getDecoder().decode(key)))
}

class AdministratorRequestTest {
    private fun id() = UUID.randomUUID().toString()
    private val binding = Binding("books.lan", 2222, "reader", "SHA256:" + "A".repeat(43), "/books", id())
    private val status = OwnerStatus(binding, id(), "1-2", 4L, true)
    private val phone = administratorPhone(binding, status.profileId, status.rootId)
    private val device = phone.device
    private val approver = administratorPhone(binding, status.profileId, status.rootId).device
    private val candidate = newDevicePublicKey()
    private val request = phone.requestAdministrator(candidate)

    private fun row(d: OwnerDevice) = RosterEntry(d.grant.owner, d.rootId, d.grantId, d.fingerprint, false)
    private val roster = listOf(row(device), row(approver)).map(::OwnerGrant)

    private fun render(): ByteArray {
        lateinit var original: ByteArray
        lateinit var copy: ByteArray
        request.render { original = it; copy = it.copyOf() }
        assertTrue(original.all { it == 0.toByte() })
        return copy
    }

    private fun frame(header: ByteArray, signature: ByteArray): ByteArray =
        ByteBuffer.allocate(4 + header.size + signature.size).putInt(header.size).put(header).put(signature).array()

    private fun invalid(wire: ByteArray): String {
        val failure = assertThrows(SetupFailure::class.java) { AdministratorRequest.parse(wire) }
        assertTrue(wire.all { it == 0.toByte() })
        return failure.reason
    }

    @Test fun canonicalPublicRequestBindsBothKeysAndRejectsMixedFrames() {
        val wire = render()
        val input = ByteBuffer.wrap(wire)
        val header = ByteArray(input.int).also { input.get(it) }
        val signature = ByteArray(input.remaining()).also { input.get(it) }
        val values = decode(header)
        assertEquals(setOf("schema", "kind", "device", "publicData", "issuedAtMillis"), values.keys)
        assertEquals("administratorRequest", values.text("kind"))
        assertEquals(candidate, values.text("publicData"))
        assertEquals(device.publicData, values.getValue("device").jsonObject.text("publicData"))
        assertTrue(wire.size < 1024)
        val scanned = AdministratorRequest.parse(wire)
        assertTrue(wire.all { it == 0.toByte() })
        assertEquals(device, scanned.device)
        assertEquals(candidate, scanned.publicData)
        assertEquals(deviceFingerprint(candidate), scanned.fingerprint)
        scanned.validate(approver, status, roster)
        assertThrows(SetupFailure::class.java) { OwnerJoin.parse(render()) }
        assertThrows(SetupFailure::class.java) { ReaderRequest.parse(render()) }
        ReaderRequest(candidate, "Reader").render { invalid(it.copyOf()) }
        val anotherOwner = administratorPhone(binding, status.profileId, status.rootId)
        anotherOwner.requestAdministrator(candidate).render {
            val foreign = AdministratorRequest.parse(it.copyOf())
            assertThrows(SetupFailure::class.java) { foreign.validate(approver, status, roster) }
        }
        val edits = listOf("publicData" to newDevicePublicKey(), "kind" to "readerRequest",
            "role" to "owner", "issuedAtMillis" to "2000")
        for ((field, value) in edits)
            invalid(frame(JsonObject(values + (field to JsonPrimitive(value))).canonical(), signature))
        val wrongRoot = header.decodeToString().replace("/books", "/other").encodeToByteArray()
        invalid(frame(wrongRoot, signature))
        invalid(frame(header + ' '.code.toByte(), signature))
        invalid(frame(header, signature + 0.toByte()))
        invalid(frame(header, signature.copyOf().apply { this[lastIndex] = (last().toInt() xor 1).toByte() }))
        for (inputBytes in listOf(ByteArray(0), ByteArray(4), ByteArray(8192), render().copyOf(20)))
            invalid(inputBytes)
    }

    @Test fun ownerSignsOnlyTheScopedRequestAndExpiredScansExplainRecovery() {
        val pair = keyPair()
        val key = PublicKeyEntry.toString(pair.public).substringAfter(' ')
        val linked = device.copy(publicData = key)
        var signs = 0
        val signer = SshSigner(pair.private, Base64.getDecoder().decode(key)) { signs++ }
        assertThrows(IllegalArgumentException::class.java) { OwnerEnrollment(device, signer).requestAdministrator(candidate) }
        for (bad in listOf(key, "", "ecdsa-sha2-nistp256 $candidate", "$candidate comment"))
            assertThrows(IllegalArgumentException::class.java) { OwnerEnrollment(linked, signer).requestAdministrator(bad) }
        assertEquals(0, signs)
        val now = System.currentTimeMillis()
        fun claim(time: Long) = AdministratorRequest.Claim(4, "administratorRequest", linked, candidate, time)
        val expired = claim(now - 11 * 60_000L)
        val future = claim(now + 5 * 60_000L)
        assertTrue(invalid(frame(expired.header(), signer.signAdministratorRequest(expired))).contains("expired"))
        assertTrue(invalid(frame(future.header(), signer.signAdministratorRequest(future))).contains("automatic time"))
        assertEquals(2, signs)
        val header = claim(now).header()
        val unscoped = Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(header); sign() }
        invalid(frame(header, unscoped))
        val expiry = request.expiresAtMillis
        request.checkTime(expiry - 1)
        request.checkTime(expiry - 11 * 60_000L)
        assertThrows(SetupFailure::class.java) { request.checkTime(expiry) }
        assertThrows(SetupFailure::class.java) { request.checkTime(expiry - 11 * 60_000L - 1) }
    }

    @Test fun bothDistinctPhonesMustBeActiveOwnersOnTheExactPinnedLibrary() {
        request.checkApprover(approver)
        for (bad in listOf(device, approver.copy(grantId = device.grantId),
                approver.copy(publicData = device.publicData), approver.copy(publicData = candidate),
                approver.copy(rootId = "3-4"), approver.copy(profileId = id())))
            assertThrows(SetupFailure::class.java) { request.checkApprover(bad) }
        for (other in listOf(binding.copy(host = "other.lan"), binding.copy(port = 22),
                binding.copy(account = "other"), binding.copy(root = "/another"), binding.copy(libraryId = id()),
                binding.copy(fingerprint = "SHA256:" + "B".repeat(42) + "A")))
            assertThrows(SetupFailure::class.java) { request.checkApprover(approver.copy(binding = other)) }
        for (changed in listOf(status.copy(binding = binding.copy(host = "other.lan")),
                status.copy(gated = false), status.copy(profileId = id()), status.copy(rootId = "1-3"),
                status.copy(revision = 3)))
            assertThrows(SetupFailure::class.java) { request.validate(approver, changed, roster) }
        for (owner in listOf(device, approver)) {
            val entry = row(owner)
            val others = roster.filterNot { it.grantId == entry.grantId }
            assertThrows(SetupFailure::class.java) { request.validate(approver, status, others) }
            for (changed in listOf(entry.copy(revoked = true), entry.copy(role = "manager"),
                    entry.copy(fingerprint = request.fingerprint), entry.copy(grantId = id()),
                    entry.copy(owner = OwnerIdentity(binding, id())), entry.copy(rootId = "1-3")))
                assertThrows(SetupFailure::class.java) { request.validate(approver, status, others + OwnerGrant(changed)) }
        }
        for (duplicate in listOf(row(device), row(device).copy(grantId = id()),
                row(device).copy(grantId = id(), fingerprint = request.fingerprint, revoked = true)))
            assertThrows(SetupFailure::class.java) { request.validate(approver, status, roster + OwnerGrant(duplicate)) }
    }
}
