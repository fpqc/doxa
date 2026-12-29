package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerDevice
import java.security.KeyPairGenerator
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class OwnerKeyPairTest : CloudTextFixture() {
    private fun id() = UUID.randomUUID().toString()
    private fun key() = KeyPairGenerator.getInstance("EC").run {
        initialize(256)
        Base64.getEncoder().encodeToString(publicBlob(generateKeyPair().public))
    }
    private val account = SftpDestination("books.example", 22, "reader", "/books",
        "SHA256:" + "A".repeat(43)).adminBinding()
    private val owner = CloudKey(account, id(), Mode.SHELL, key(), "fixture")
    private val device = OwnerDevice(account.copy(libraryId = id()), id(), "1-2", id(), key())

    @Test fun firstEnrollmentRemainsPendingUntilBothKeysAreVerified() {
        val pending = OwnerKeyPair.bind(null, owner, device, verified = false)
        assertFalse(pending.verified)
        val restored = Json.decodeFromString<OwnerKeyPair>(Json.encodeToString(pending))
        assertEquals(pending, restored)
        val verified = OwnerKeyPair.bind(restored, owner, device, verified = true)
        assertTrue(verified.verified)
        assertEquals(verified, OwnerKeyPair.bind(verified, owner, device, verified = false))
    }

    @Test fun cannotRetargetAnExistingPairOrUseASharedPublicKey() {
        val pair = OwnerKeyPair.bind(null, owner, device, verified = true)
        for (other in listOf(device.copy(binding = device.binding.copy(libraryId = id())),
            device.copy(rootId = "1-3"), device.copy(profileId = id()), device.copy(grantId = id()),
            device.copy(publicData = key()))) {
            assertThrows(SetupFailure::class.java) { OwnerKeyPair.bind(pair, owner, other, verified = true) }
        }
        for (other in listOf(owner.copy(binding = account.copy(account = "other")),
            owner.copy(binding = account.copy(host = "elsewhere")), owner.copy(binding = account.copy(root = "/other")),
            owner.copy(binding = account.copy(port = 2222)), owner.copy(binding = account.copy(fingerprint = "SHA256:" + "B".repeat(43))),
            owner.copy(purpose = Mode.SFTP), owner.copy(publicData = device.publicData))) {
            assertThrows(SetupFailure::class.java) { OwnerKeyPair.bind(null, other, device, verified = true) }
        }
        assertFalse(pair.matches(owner.copy(id = id()), device))
        assertFalse(pair.matches(owner.copy(publicData = key()), device))
    }

    @Test fun promotionOnlyPairsTheVerifiedGrantThatRequestedIt() {
        val requested = owner.copy(requestedBy = device.grantId)
        assertThrows(IllegalArgumentException::class.java) {
            OwnerKeyPair.bind(null, requested, device, verified = false)
        }
        assertThrows(SetupFailure::class.java) {
            OwnerKeyPair.bind(null, requested, device.copy(grantId = id()), verified = true)
        }
        assertTrue(OwnerKeyPair.bind(null, requested, device, verified = true).matches(requested, device))
    }
}
