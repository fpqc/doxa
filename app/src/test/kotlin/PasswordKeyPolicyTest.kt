package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class PasswordKeyPolicyTest {
    private val target = SftpDestination("server.example", 2222, "reader", "/library", "SHA256:" + "A".repeat(43))
    private val generated = CloudKey(target.adminBinding(), UUID.randomUUID().toString(), Mode.SHELL,
        "fixture", "fixture", generatedHere = true)

    @Test fun provisioningIsOnlyForGeneratedFullAccessKeysAtThePinnedDestination() {
        assertTrue(generated.canInstallFromPassword(target))
        assertFalse(generated.copy(generatedHere = false).canInstallFromPassword(target))
        assertFalse(generated.copy(requestedBy = UUID.randomUUID().toString()).canInstallFromPassword(target))
        assertFalse(generated.copy(purpose = Mode.RESTRICTED).canInstallFromPassword(target))
        for (other in listOf(target.copy(fingerprint = null), target.copy(user = "other"),
            target.copy(folder = "/other"), target.copy(host = "other"), target.copy(port = 22),
            target.copy(fingerprint = "SHA256:" + "B".repeat(43))))
            assertFalse(generated.canInstallFromPassword(other))
    }
}
