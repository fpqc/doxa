package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CloudVaultAliasTest {
    private val binding = Binding("host.example", 2222, "reader", "SHA256:fixture",
        "/books/Été \"one\"", "12345678-1234-4234-9234-123456789abc")
    private val legacy = "/data/user/11/io.github.fpqc.doxa/no_backup"
    private val namespace = "12345678-1234-4321-9876-123456789abc"

    @Test fun resolvingHomeAndReusingOwnerKeyKeepTheHardwareAlias() {
        val original = binding.copy(root = io.github.fpqc.doxa.cloudlibrary.v3.HOME_LIBRARY)
        val key = CloudKey(original, namespace, io.github.fpqc.doxa.cloudlibrary.v3.Mode.SHELL, "AA==", "test")
        val resolved = key.copy(binding = binding.copy(root = "/srv/reader/Library"), homeAlias = true)
        val reused = resolved.copy(binding = binding.copy(host = "elsewhere"), originalBinding = original)
        assertEquals(key.alias, resolved.alias)
        assertEquals(key.alias, reused.alias)
        assertNotEquals(key.alias, reused.copy(originalBinding = null).alias)
    }

    @Test fun fixedAliasesPreserveOriginalFieldOrderEscapingAndUtf8() {
        assertEquals("doxa.ssh.vrhMFbGHzjcwUfmKDVDN5RIEIGaeyryQZ9V2oAtqlUc", cloudSshAlias(binding, legacy))
        assertEquals("doxa.ssh.X4VW5jjNCXJ6vY3lPIu7n2vQ3Mow-l5gqcggm0vtN_s", cloudSshAlias(binding, namespace))
    }

    @Test fun bothFormatsBindTheEntireConnection() {
        for (scope in listOf(legacy, namespace)) {
            val expected = cloudSshAlias(binding, scope)
            for (other in listOf(
                binding.copy(host = "other"), binding.copy(port = 22), binding.copy(account = "other"),
                binding.copy(fingerprint = "SHA256:other"), binding.copy(root = "/other"),
                binding.copy(libraryId = "12345678-1234-4234-9234-123456789abd")
            )) assertNotEquals(expected, cloudSshAlias(other, scope))
        }
        assertNotEquals(cloudSshAlias(binding, legacy), cloudSshAlias(binding, "$legacy/other"))
        assertNotEquals(cloudSshAlias(binding, namespace),
            cloudSshAlias(binding, "12345678-1234-4321-9876-123456789abd"))
    }
}
