package io.github.fpqc.doxa.cloudlibrary.v4

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import io.github.fpqc.doxa.cloudlibrary.UntrustedServer
import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*
import org.apache.sshd.common.config.keys.PublicKeyEntry
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Base64
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

internal fun newDevicePublicKey(): String {
    val pair = KeyPair.genKeyPair(JSch(), KeyPair.ECDSA, 256)
    return try { Base64.getEncoder().encodeToString(pair.publicKeyBlob) } finally { pair.dispose() }
}

class OwnerLinksTest {
    @get:Rule val temp = TemporaryFolder()

    private fun id() = UUID.randomUUID().toString()
    private val pin = "SHA256:" + "A".repeat(43)
    private val binding = Binding("127.0.0.1", 22, "reader", pin, "/books", id())
    private val owner = OwnerIdentity(binding, id())
    private val access = ProfileAccess(owner, "manager", id(), "1-2", isOwner = true)

    private fun link(blob: String, account: OwnerIdentity = owner): LinkIdentity {
        val grant = GateGrant(account, "1-2", blob)
        return LinkIdentity(account, "1-2", access.grantId!!, grant.grantId, 1800000000000, grant.fingerprint)
    }

    private fun frame(ticket: OwnerTicket): ByteArray {
        lateinit var frame: ByteArray
        lateinit var rendered: ByteArray
        ticket.render { frame = it.copyOf(); rendered = it }
        assertTrue(rendered.all { it == 0.toByte() })
        assertThrows(IllegalStateException::class.java) { ticket.render { fail() } }
        return frame
    }

    @Test fun ticketIsSingleUseAndClearsInputsOnSuccessFailureOrCancellation() {
        val ticket = OwnerTicket.issue { link(it) }
        val buffer = frame(ticket)
        val truncated = buffer.copyOf(12)
        val appended = buffer + "trailing text".encodeToByteArray()
        assertThrows(SetupFailure::class.java) { OwnerTicket.scan(appended) }
        assertTrue(appended.all { it == 0.toByte() })
        val wrongRole = buffer.copyOf()
        val role = "\"role\":\"manager\"".encodeToByteArray()
        val start = wrongRole.indices.first { i -> role.indices.all { wrongRole[i + it] == role[it] } }
        wrongRole[start + 8] = 'g'.code.toByte()
        val scanned = OwnerTicket.scan(buffer)
        assertEquals(ticket.link, scanned.link)
        assertTrue(buffer.all { it == 0.toByte() })
        assertThrows(IllegalArgumentException::class.java) { scanned.redeem(false, "Phone") { error("No consent") } }
        assertThrows(IllegalStateException::class.java) { scanned.render { fail() } }
        for (malformed in listOf(truncated, wrongRole, ByteArray(8192) { 1 })) {
            assertThrows(IllegalArgumentException::class.java) { OwnerTicket.scan(malformed) }
            assertTrue(malformed.all { it == 0.toByte() })
        }
        val closed = OwnerTicket.issue { link(it) }
        closed.close()
        assertThrows(IllegalStateException::class.java) { closed.render { fail() } }
        val interrupted = OwnerTicket.issue { link(it) }
        lateinit var transient: ByteArray
        assertThrows(IllegalStateException::class.java) {
            interrupted.render { transient = it; error("cancelled") }
        }
        assertTrue(transient.all { it == 0.toByte() })
        assertThrows(IllegalStateException::class.java) { interrupted.render { fail() } }
    }

    @Test fun hostPinPrecedesTemporaryAuthenticationAndDeviceGeneration() {
        val server = SshServer.setUpDefaultServer()
        server.host = "127.0.0.1"
        server.port = 0
        server.keyPairProvider = SimpleGeneratorHostKeyProvider(temp.root.resolve("host").toPath())
        var authorized = ""
        val attempts = AtomicInteger()
        server.setPublickeyAuthenticator { user, presented, _ ->
            attempts.incrementAndGet()
            user == binding.account && PublicKeyEntry.toString(presented) == "ecdsa-sha2-nistp256 $authorized"
        }
        server.start()
        try {
            fun scan(fp: String): OwnerTicket {
                val source = OwnerTicket.issue { blob ->
                    authorized = blob
                    link(blob, owner.copy(binding = binding.copy(port = server.port, fingerprint = fp)))
                }
                return OwnerTicket.scan(frame(source))
            }
            val mismatched = scan(pin)
            val trusted = assertThrows(UntrustedServer::class.java) {
                mismatched.redeem(true, "Phone") { error("No key before authentication") }
            }.fingerprint
            assertEquals(0, attempts.get())
            assertThrows(IllegalStateException::class.java) { mismatched.render { fail() } }
            val connected = scan(trusted)
            var prompted = false
            assertThrows(IllegalStateException::class.java) {
                connected.redeem(true, "Phone") {
                    prompted = true
                    error("User cancelled device key creation")
                }
            }
            assertTrue(attempts.get() > 0 && prompted)
            assertThrows(IllegalStateException::class.java) { connected.render { fail() } }
        } finally {
            server.stop(true)
        }
    }

    @Test fun onlyTheIssuerCanConfirmAnExactPendingCandidate() {
        val token = link(newDevicePublicKey())
        val candidate = LinkCandidate(id(), GateGrant(owner, "1-2", newDevicePublicKey()).fingerprint, "Office")
        val pending = LinkReceipt(token, LinkState.PENDING, candidate)
        val calls = mutableListOf<String>()
        val api = OwnerLinks(access) { command, args ->
            calls.add(command)
            assertEquals("confirm", command)
            assertEquals(token.invitationId, args.text("invitationId"))
            assertEquals(candidate.grantId, args.text("grantId"))
            assertEquals(candidate.fingerprint, args.text("fingerprint"))
            assertEquals(JsonPrimitive(true), args["confirmed"])
            buildJsonObject {
                put("state", "confirmed")
                put("libraryId", binding.libraryId)
                put("profileId", owner.profileId)
                put("rootId", token.rootId)
                put("role", "manager")
                put("accessModel", "users-v1")
                put("isOwner", true)
                put("accessRevision", 1)
                put("issuerId", token.issuerId)
                put("invitationId", token.invitationId)
                put("temporaryFingerprint", token.temporaryFingerprint)
                put("expiresAtMillis", token.expiresAtMillis)
                put("grantId", candidate.grantId)
                put("fingerprint", candidate.fingerprint)
                put("label", candidate.label)
            }
        }
        assertThrows(IllegalArgumentException::class.java) { api.invite(id(), false) }
        assertThrows(IllegalArgumentException::class.java) { api.confirm(pending, candidate.fingerprint, false) }
        assertThrows(IllegalArgumentException::class.java) { api.confirm(pending, token.temporaryFingerprint, true) }
        for (wrong in listOf(token.copy(issuerId = id()), token.copy(rootId = "2-3"),
            token.copy(owner = owner.copy(profileId = id())), token.copy(owner = owner.copy(binding = binding.copy(port = 2222))))) {
            assertThrows(IllegalArgumentException::class.java) {
                api.confirm(pending.copy(link = wrong), candidate.fingerprint, true)
            }
        }
        for (wrong in LinkState.entries.filterNot { it == LinkState.PENDING }) {
            assertThrows(IllegalArgumentException::class.java) {
                api.confirm(pending.copy(state = wrong), candidate.fingerprint, true)
            }
        }
        for (invalid in listOf("", " ", "name\nline", "é".repeat(33)))
            assertThrows(IllegalArgumentException::class.java) { candidate.copy(label = invalid) }
        assertTrue(calls.isEmpty())
        assertEquals(LinkState.CONFIRMED, api.confirm(pending, candidate.fingerprint, true).state)
        assertEquals(listOf("confirm"), calls)
    }
}
