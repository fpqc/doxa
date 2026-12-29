package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import io.github.fpqc.doxa.cloudlibrary.v4.SetupKeyReview
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class SetupKeyRemovalTest {
    private val target = SftpDestination("books.example", 2222, "reader", "/books", "SHA256:" + "A".repeat(43))
    private val setupPublicData = Base64.getEncoder().encodeToString("setup".encodeToByteArray())
    private val owner = CloudKey(target.adminBinding(), UUID.randomUUID().toString(), Mode.SHELL,
        Base64.getEncoder().encodeToString("owner".encodeToByteArray()), "fixture", generatedHere = true)

    @Test fun onlySuccessfulOwnerLoginWithADistinctSetupKeyEnablesInspection() = runTest {
        var verified = false
        assertNull(VerifiedSetupKey.afterLogin(target, owner, null) { verified = true })
        assertTrue(verified)
        val failed = runCatching {
            VerifiedSetupKey.afterLogin(target, owner, setupPublicData) { throw IOException("lost reply") }
        }
        assertTrue(failed.exceptionOrNull() is IOException)
        for (bad in listOf(owner.copy(publicData = setupPublicData), owner.copy(generatedHere = false),
            owner.copy(requestedBy = UUID.randomUUID().toString()), owner.copy(purpose = Mode.SFTP))) {
            assertTrue(runCatching { VerifiedSetupKey.afterLogin(target, bad, setupPublicData) {} }.isFailure)
        }
        val changedPin = target.copy(fingerprint = "SHA256:" + "B".repeat(43))
        assertTrue(runCatching { VerifiedSetupKey.afterLogin(changedPin, owner, setupPublicData) {} }.isFailure)
        assertEquals(setupPublicData, VerifiedSetupKey.afterLogin(target, owner, setupPublicData) {}?.publicData)
    }

    @Test fun confirmationCannotBeReusedForAnotherAccountOwnerOrReview() = runTest {
        val source = requireNotNull(VerifiedSetupKey.afterLogin(target, owner, setupPublicData) {})
        fun review(server: SftpDestination = target, fingerprint: String = source.fingerprint): SetupKeyReview = mockk {
            every { host } returns server.host
            every { port } returns server.port
            every { user } returns server.user
            every { setupFingerprint } returns fingerprint
        }
        val prompt = SetupRemoval(source, review())
        assertTrue(prompt.approved(prompt, owner, exclusive = true))
        assertFalse(prompt.approved(prompt, owner, exclusive = false))
        assertFalse(prompt.approved(null, owner, exclusive = true))
        assertFalse(prompt.approved(SetupRemoval(source, review()), owner, exclusive = true))
        assertFalse(prompt.approved(prompt, owner.copy(id = UUID.randomUUID().toString()), exclusive = true))
        for (other in listOf(target.copy(user = "other"), target.copy(host = "other.example"), target.copy(port = 22))) {
            assertThrows(IllegalArgumentException::class.java) { SetupRemoval(source, review(other)) }
        }
        assertThrows(IllegalArgumentException::class.java) { SetupRemoval(source, review(fingerprint = owner.fingerprint)) }
    }
}
