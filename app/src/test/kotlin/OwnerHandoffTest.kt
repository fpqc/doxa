package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerDevice
import java.security.KeyPairGenerator
import java.util.Base64
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class OwnerHandoffTest : CloudTextFixture() {
    private fun id() = UUID.randomUUID().toString()
    private val key = KeyPairGenerator.getInstance("EC").run {
        initialize(256)
        Base64.getEncoder().encodeToString(publicBlob(generateKeyPair().public))
    }
    private val endpoint = Binding("example.org", 22, "books", "SHA256:" + "A".repeat(43), "/books", id())
    private val device = OwnerDevice(endpoint, id(), "1-2", id(), key)
    private val gate = ConnectionState(endpoint, Mode.RESTRICTED, rootId = device.rootId, profileId = device.profileId,
        profileKey = "a".repeat(64), grantFingerprint = device.fingerprint, grantId = device.grantId)
    private val personal = ConnectionState(endpoint, Mode.SFTP, sftpWarningAccepted = true,
        rootId = gate.rootId, profileId = gate.profileId, profileKey = "b".repeat(64))

    @Test fun onlyPairedOwnerAndExactLibraryCanOfferTheHandoff() {
        assertTrue(gate.matchesHandoffOwner(device))
        assertTrue(personal.matchesHandoffOwner(device))
        for (changed in listOf(gate.copy(readerRole = "manager"), gate.copy(grantId = id()),
            gate.copy(grantFingerprint = "SHA256:other"), gate.copy(profileId = id()),
            gate.copy(binding = endpoint.copy(root = "/other")), gate.copy(rootId = "1-3"),
            personal.copy(rootId = null), personal.copy(profileKey = null)))
            assertFalse(changed.matchesHandoffOwner(device))
    }

    @Test fun onlyRestrictedReactivationCanProceedWithoutAWithdrawalReview() {
        assertFalse(gate.canSwitchOwnerTransport(personal, null))
        assertTrue(personal.canSwitchOwnerTransport(gate, null))
        assertFalse(personal.canSwitchOwnerTransport(gate.copy(rootId = "2-3"), null))
        assertFalse(personal.canSwitchOwnerTransport(gate.copy(readerRole = "manager"), null))
        assertFalse(personal.canSwitchOwnerTransport(gate.copy(profileId = id()), null))
        assertFalse(personal.canSwitchOwnerTransport(gate.copy(binding = endpoint.copy(port = 2222)), null))
        assertFalse(personal.canSwitchOwnerTransport(personal.copy(profileKey = gate.profileKey), null))
    }
}
