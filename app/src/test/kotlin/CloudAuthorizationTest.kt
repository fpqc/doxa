package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.*
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyPairGenerator
import java.util.Base64
import java.util.UUID

class CloudAuthorizationTest {
    private val endpoint = SftpDestination("host", 22, "reader", "/books", "SHA256:fixture")

    @Test fun fullAccessCannotLeakAcrossActivitiesEndpointsOrSessions() {
        var time = 0L
        val window = CloudAuthorization { time }
        val pending = window.begin()
        window.lock()
        assertFalse(window.grant(pending, endpoint))
        val ticket = window.begin()
        assertTrue(window.grant(ticket, endpoint))
        assertFalse(window.grant(ticket, endpoint))
        val old = window.guard(endpoint)
        old()
        for (other in listOf(endpoint.copy(folder = "/other"), endpoint.copy(host = "other"),
            endpoint.copy(fingerprint = "SHA256:changed"), endpoint.copy(user = "someone")))
            assertThrows(SetupFailure::class.java) { window.guard(other)() }
        window.background()
        time += 90000
        window.foreground()
        old()
        window.background()
        time += 90001
        assertThrows(SetupFailure::class.java) { old() }
        window.foreground()
        assertTrue(window.grant(window.begin(), endpoint))
        assertThrows(SetupFailure::class.java) { old() }
        time += 899999
        window.guard(endpoint)()
        time++
        assertFalse(window.active())
    }

    @Test fun reauthenticationCannotReopenAnExpiredSetupOrAnOldPrompt() {
        var time = 1_000L
        val window = CloudAuthorization { time }
        val cancelled = window.begin()
        val current = window.begin()
        assertFalse(window.grant(cancelled, endpoint))
        assertTrue(window.grant(current, endpoint))
        val first = window.guard(endpoint)
        first()
        time += 900_000
        assertThrows(SetupFailure::class.java) { first() }
        assertTrue(window.grant(window.begin(), endpoint))
        assertThrows(SetupFailure::class.java) { first() }
        val second = window.guard(endpoint)
        window.background()
        time += 90_001
        window.foreground()
        assertThrows(SetupFailure::class.java) { second() }
        assertFalse(window.grant(window.begin(), endpoint.copy(fingerprint = null)))
    }

    @Test fun forcedCommandAcceptsOnlyValidatedPathsAndGeneratedPublicMaterial() {
        val gen = KeyPairGenerator.getInstance("EC").apply { initialize(256) }
        val blob = publicBlob(gen.generateKeyPair().public)
        val key = CloudKey(endpoint.adminBinding(), UUID.randomUUID().toString(), Mode.RESTRICTED,
            Base64.getEncoder().encodeToString(blob), "Software", "/home/user/bin/doxa-remote")
        val line = key.line()
        assertTrue(line.startsWith("restrict,command=\"/home/user/bin/doxa-remote --root /books\" ecdsa-sha2-nistp256 "))
        assertTrue(line.endsWith("doxa-device-${key.id}"))
        assertNotEquals(key.alias, key.copy(purpose = Mode.SHELL).alias)
        for (root in listOf("/a b", "/a/;id", "/a/\"b", "/a/$(id)", "/a/é", "/foo|echo")) {
            assertThrows(SetupFailure::class.java) { key.copy(binding = key.binding.copy(root = root)).line() }
            assertThrows(SetupFailure::class.java) { key.copy(launcher = "$root/doxa-remote").line() }
        }
        assertThrows(IllegalArgumentException::class.java) { key.copy(publicData = "abc\ncommand=bad").line() }
    }
}
