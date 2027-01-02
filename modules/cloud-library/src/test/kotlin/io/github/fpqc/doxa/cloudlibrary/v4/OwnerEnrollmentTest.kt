package io.github.fpqc.doxa.cloudlibrary.v4

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import io.github.fpqc.doxa.cloudlibrary.SshSigner
import io.github.fpqc.doxa.cloudlibrary.UntrustedServer
import io.github.fpqc.doxa.cloudlibrary.importSshIdentity
import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.apache.sshd.common.AttributeRepository.AttributeKey
import org.apache.sshd.common.config.keys.PublicKeyEntry
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.command.AbstractCommandSupport
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class OwnerEnrollmentTest {
    @get:Rule val temp = TemporaryFolder()
    private fun id() = UUID.randomUUID().toString()
    private val binding = Binding("127.0.0.1", 22, "reader", "SHA256:" + "A".repeat(43), "/books", id())

    private class DeviceKey {
        private val key = KeyPair.genKeyPair(JSch(), KeyPair.ECDSA, 256).let { pair ->
            try {
                val pem = ByteArrayOutputStream().also { pair.writePrivateKey(it) }.toByteArray()
                try { requireNotNull(importSshIdentity(pem, "")) } finally { pem.fill(0) }
            } finally { pair.dispose() }
        }
        val signer = SshSigner(key.key, key.blob)
        val data: String = Base64.getEncoder().encodeToString(key.blob)
    }

    @Test fun savedBindingContainsOnlyPublicFieldsAndRejectsTheWrongSignerBeforeConnecting() {
        val device = OwnerDevice(binding, id(), "1-2", id(), newDevicePublicKey())
        validateOwnerEndpoint(binding, device.profileId, device.rootId)
        assertThrows(IllegalArgumentException::class.java) { validateOwnerEndpoint(binding, binding.libraryId, device.rootId) }
        assertThrows(IllegalArgumentException::class.java) { validateOwnerEndpoint(binding, device.profileId, "broken") }
        val json = Json.encodeToString(OwnerDevice.serializer(), device)
        assertEquals(setOf("binding", "profileId", "rootId", "grantId", "publicData"), Json.parseToJsonElement(json).jsonObject.keys)
        val saved = Json.decodeFromString(OwnerDevice.serializer(), json)
        assertEquals(device, saved)
        assertEquals(device.fingerprint, saved.fingerprint)
        assertEquals(device.grant.line("/home/reader"), saved.line("/home/reader"))
        assertThrows(IllegalArgumentException::class.java) { saved.copy(binding = binding.copy(fingerprint = "SHA256:")) }
        assertThrows(IllegalArgumentException::class.java) { saved.copy(grantId = saved.profileId) }
        assertThrows(IllegalArgumentException::class.java) { saved.copy(publicData = "invalid") }
        val client = OwnerEnrollment(saved, DeviceKey().signer)
        assertThrows(SetupFailure::class.java) { client.verify() }
        assertThrows(IllegalArgumentException::class.java) { client.issue(id(), false) { fail() } }
    }

    @Test fun scannerConsumesMalformedAndDeclinedFramesWithoutGeneratingADevice() {
        val malformed = ByteArray(36) { 0x40 }
        assertThrows(SetupFailure::class.java) { OwnerJoin.parse(malformed) }
        assertTrue(malformed.all { it == 0.toByte() })
        val owner = OwnerIdentity(binding, id())
        val source = OwnerTicket.issue { blob ->
            val grant = GateGrant(owner, "1-2", blob)
            LinkIdentity(owner, grant.rootId, id(), grant.grantId, 1800000000000, grant.fingerprint)
        }
        source.render { frame ->
            OwnerJoin.parse(frame).use { scan ->
                assertTrue(frame.all { it == 0.toByte() })
                assertEquals(binding, scan.binding)
                assertThrows(IllegalArgumentException::class.java) {
                    scan.redeem(false, "Tablet") { error("No device key without approval") }
                }
                assertThrows(IllegalStateException::class.java) {
                    scan.redeem(true, "Tablet") { error("No key on retry") }
                }
            }
        }
    }

    /** A disposable sshd with only restricted device commands. No shell, SFTP or password login. */
    @Test fun linkAcrossPinnedSessionsAndVerifyNewGrantWithTheRealGate() = with(GateFixture(temp, binding)) {
        val invitation = id()
        val grants = ConcurrentHashMap<String, GateGrant>()
        val selected = AttributeKey<Host>()
        val server = SshServer.setUpDefaultServer()
        server.host = binding.host
        server.port = 0
        server.keyPairProvider = SimpleGeneratorHostKeyProvider(temp.root.resolve("host").toPath())
        server.setPublickeyAuthenticator { user, presented, session ->
            val key = PublicKeyEntry.toString(presented)
            val grant = grants[key]
            val route = when {
                user != binding.account -> null
                grant != null -> hostFor(grant)
                managed.readLines().any { " --invite $invitation " in it && " $key " in it } ->
                    hostFor(null, invitation)
                else -> null
            }
            if (route != null) session.setAttribute(selected, route)
            route != null
        }
        server.setCommandFactory { channel, command ->
            check(command == "false")
            val route = requireNotNull(channel.session.getAttribute(selected))
            object : AbstractCommandSupport(command, null) {
                override fun run() {
                    try {
                        route.execute(command, inputStream) { it.copyTo(outputStream) }
                        outputStream.flush()
                        onExit(0)
                    } catch (e: Throwable) {
                        onExit(1)
                        throw e
                    }
                }
            }
        }
        server.start()
        try {
            install()
            val phone = DeviceKey()
            val probe = OwnerDevice(endpoint.copy(port = server.port), id(), "1-2", id(), phone.data)
            val pin = assertThrows(UntrustedServer::class.java) { OwnerEnrollment(probe, phone.signer).verify() }
            val deviceBinding = probe.binding.copy(fingerprint = pin.fingerprint)
            val owner = OwnerIdentity(deviceBinding, probe.profileId)
            val device = GateAdmin(hostFor(null), deviceBinding).use { admin ->
                val state = admin.initialize(owner)
                val authorized = probe.copy(binding = deviceBinding, rootId = state.rootId)
                admin.grant(authorized.grant)
                val active = admin.activate(state, authorized.grant, exclusive = true)
                admin.enableLinks(active, exclusive = true)
                authorized
            }
            grants["ecdsa-sha2-nistp256 " + phone.data] = device.grant
            val issuer = OwnerEnrollment(device, phone.signer)
            issuer.verify()
            lateinit var transient: ByteArray
            lateinit var frame: ByteArray
            val issued = issuer.issue(invitation, true) {
                transient = it
                frame = it.copyOf()
            }
            assertEquals(LinkState.ISSUED, issued.state)
            assertTrue(transient.all { it == 0.toByte() })
            val tablet = DeviceKey()
            val linked = OwnerJoin.parse(frame).use { scan ->
                assertTrue(frame.all { it == 0.toByte() })
                assertEquals(issued.invitationId, scan.invitationId)
                assertEquals(issued.expiresAtMillis, scan.expiresAtMillis)
                scan.redeem(true, "Tablet") {
                    OwnerDevice(it.binding, it.profileId, it.rootId, id(), tablet.data)
                }
            }
            val pending = issuer.status(invitation)
            assertEquals(LinkState.PENDING, pending.state)
            assertEquals(LinkCandidate(linked.grantId, linked.fingerprint, "Tablet"), pending.candidate)
            val client = OwnerEnrollment(linked, tablet.signer)
            grants["ecdsa-sha2-nistp256 " + tablet.data] = linked.grant
            assertThrows(SetupFailure::class.java) { client.verify() }
            assertThrows(IllegalArgumentException::class.java) { issuer.confirm(pending, device.fingerprint, true) }
            assertThrows(IllegalArgumentException::class.java) { issuer.confirm(pending, linked.fingerprint, false) }
            assertEquals(LinkState.CONFIRMED, issuer.confirm(pending, linked.fingerprint, true).state)
            assertTrue(linked.line(account.path) in managed.readLines().map { it.substringBefore(" Doxa: ") })
            client.verify()
            val queue = TransferQueue()
            client.openProvider(queue).use { provider ->
                assertEquals(linked.binding, provider.state.binding)
                assertEquals(linked.rootId, provider.state.rootId)
                assertEquals(Mode.RESTRICTED, provider.state.mode)
                assertEquals(0L, provider.request(Command.STAT).long("revision"))
                val bytes = "Original EPUB bytes".encodeToByteArray()
                val book = BookGeneration(linked.binding.libraryId, bytes.sha(), kotlin.uuid.Uuid.generateV7().toString())
                val entry = EntryRecord.create(book, bytes.size.toLong(), "book.epub", "EPUB",
                    kotlinx.serialization.json.buildJsonObject {}, 1)
                assertEquals(entry, provider.publish(entry, id(), null, { bytes.inputStream() }) {}.books[book.bookHash])
                issuer.openProvider().use { first ->
                    assertEquals(first.state.profileId, provider.state.profileId)
                    assertNotEquals(first.state.profileKey, provider.state.profileKey)
                    val snapshot = first.discover().inventory
                    assertTrue(snapshot.projected)
                    val received = snapshot.books.getValue(book.bookHash)
                    val output = ByteArrayOutputStream()
                    first.verify(received, output)
                    assertArrayEquals(bytes, output.toByteArray())
                    val removal = first.prepareRemoval(received, id(), null, 2)
                    assertEquals("complete", first.removeConfirmed(removal, removal.digest))
                    assertEquals("tombstoned", first.reconcileRemoval(removal.scope))
                }
                assertTrue(provider.discover().inventory.books.isEmpty())
            }
            assertTrue(queue.snapshot().isEmpty())
            val another = client.issue(id(), true) {}
            assertEquals(LinkState.CANCELLED, client.cancel(another.invitationId).state)
        } finally { server.stop(true) }
    }
}
