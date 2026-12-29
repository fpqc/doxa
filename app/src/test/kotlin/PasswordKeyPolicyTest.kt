package io.github.fpqc.doxa

import android.security.keystore.KeyProperties
import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class PasswordKeyPolicyTest {
    private val target = SftpDestination("server.example", 2222, "reader", "/library", "SHA256:" + "A".repeat(43))
    private val generated = CloudKey(target.adminBinding(), UUID.randomUUID().toString(), Mode.SHELL,
        "fixture", "fixture", generatedHere = true)

    @Test fun setupKeyProvisioningRequiresConfirmedHardwareProtection() {
        requireOwnerHardware(KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT)
        requireOwnerHardware(KeyProperties.SECURITY_LEVEL_STRONGBOX)
        for (level in listOf(KeyProperties.SECURITY_LEVEL_SOFTWARE, KeyProperties.SECURITY_LEVEL_UNKNOWN, 99)) {
            val failure = assertThrows(SetupFailure::class.java) { requireOwnerHardware(level) }
            assertTrue(failure.reason.contains("connect once"))
        }
    }

    @Test fun provisioningIsOnlyForGeneratedFullAccessKeysAtThePinnedDestination() {
        assertTrue(generated.canInstallFromSetup(target))
        assertFalse(generated.copy(generatedHere = false).canInstallFromSetup(target))
        assertFalse(generated.copy(requestedBy = UUID.randomUUID().toString()).canInstallFromSetup(target))
        assertFalse(generated.copy(purpose = Mode.RESTRICTED).canInstallFromSetup(target))
        for (other in listOf(target.copy(fingerprint = null), target.copy(user = "other"),
            target.copy(folder = "/other"), target.copy(host = "other"), target.copy(port = 22),
            target.copy(fingerprint = "SHA256:" + "B".repeat(43))))
            assertFalse(generated.canInstallFromSetup(other))
    }
}
