package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.*
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyPairGenerator
import java.util.Base64
import java.util.UUID

class CloudAuthorizationTest : CloudTextFixture() {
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

    @Test fun onlyTheLinkedOwnerOfTheCurrentLibraryCanRequestShellAccess() {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        fun id() = UUID.randomUUID().toString()
        val binding = endpoint.copy(fingerprint = "SHA256:" + "A".repeat(43)).adminBinding().copy(libraryId = id())
        val owner = io.github.fpqc.doxa.cloudlibrary.v4.OwnerDevice(binding, id(), "1-2", id(),
            Base64.getEncoder().encodeToString(publicBlob(pair.public)))
        val active = ConnectionState(binding, Mode.RESTRICTED, rootId = owner.rootId, profileId = owner.profileId,
            grantId = owner.grantId, grantFingerprint = owner.fingerprint)
        assertTrue(owner.matchesOwner(active))
        assertFalse(owner.matchesOwner(null))
        assertFalse(owner.matchesOwner(active.copy(grantId = id())))
        assertFalse(owner.matchesOwner(active.copy(grantFingerprint = null)))
        for (role in listOf("manager", "guest", "friend"))
            assertFalse(owner.matchesOwner(active.copy(readerRole = role)))
        assertFalse(owner.matchesOwner(active.copy(mode = Mode.SFTP)))
        assertFalse(owner.matchesOwner(active.copy(rootId = "2-3")))
        assertFalse(owner.matchesOwner(active.copy(profileId = id())))
        assertFalse(owner.matchesOwner(active.copy(binding = binding.copy(libraryId = id()))))
    }

    @Test fun administratorTagCannotTurnADeviceKeyIntoAShellLogin() {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val data = Base64.getEncoder().encodeToString(publicBlob(pair.public))
        val id = UUID.randomUUID().toString()
        val grant = UUID.randomUUID().toString()
        val manual = CloudKey(endpoint.adminBinding(), id, Mode.SHELL, data, "fixture")
        val key = manual.copy(requestedBy = grant)
        assertEquals("restrict ecdsa-sha2-nistp256 $data doxa-full-$id", manual.line())
        assertEquals("restrict ecdsa-sha2-nistp256 $data doxa-admin-$grant", key.line())
        assertEquals(key.alias, manual.alias)
        assertThrows(IllegalArgumentException::class.java) { key.copy(purpose = Mode.SFTP).line() }
        assertThrows(IllegalArgumentException::class.java) { key.copy(requestedBy = "$grant\nother").line() }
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
