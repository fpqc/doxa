package io.github.fpqc.doxa

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerJoin
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerDevice
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerKeyInvitation
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerKeyReply
import io.github.fpqc.doxa.cloudlibrary.SshSigner
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudTicketQrInteropTest {
    @Test fun rotatedBinaryInvitationReachesConsentWithoutConnecting() {
        checkTicket("manager", true)
        checkTicket("manager", false)
        checkTicket("friend", false)
        for (role in listOf("guest", "friend", "manager")) checkTicket(role, false, fromOwner = true)
    }

    @Test fun fullAccessInvitationAndSignedResponseSurviveTheCameraCodec() {
        fun id() = UUID.randomUUID().toString()
        fun pair() = java.security.KeyPairGenerator.getInstance("EC").apply {
            initialize(java.security.spec.ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        fun scan(frame: ByteArray): ByteArray = CloudInviteCode.encode(frame).use { code ->
            val side = code.size * 5
            val pixels = ByteArray(side * side) { i ->
                if (code[i / side / 5, (side - 1 - i % side) / 5]) 0 else -1
            }
            requireNotNull(CloudInviteCode.scan(pixels, side))
        }
        val binding = Binding("books.example", 2222, "owner", "SHA256:" + "A".repeat(43), "/books", id())
        val owner = OwnerDevice(binding, id(), "17-31", id(),
            Base64.getEncoder().encodeToString(publicBlob(pair().public)))
        val offer = OwnerKeyInvitation.create(owner)
        val key = pair()
        val keyId = id()
        var approved: OwnerKeyReply? = null
        offer.render { wire ->
            val frame = scan(wire)
            assertTrue(OwnerKeyInvitation.recognizes(frame))
            val ticket = OwnerKeyInvitation.parse(frame)
            assertEquals(offer, ticket)
            ticket.request(SshSigner(key.private, publicBlob(key.public)), keyId, "Tablet").render {
                val response = scan(it)
                assertTrue(!OwnerKeyInvitation.recognizes(response))
                approved = OwnerKeyReply.parse(response, offer)
            }
        }
        assertEquals(keyId, approved?.keyId)
        assertEquals(Base64.getEncoder().encodeToString(publicBlob(key.public)), approved?.publicData)
    }

    private fun checkTicket(role: String, owner: Boolean, fromOwner: Boolean = false) {
        fun id() = UUID.randomUUID().toString()
        val binding = Binding("books.example", 2222, "reader", "SHA256:" + "A".repeat(43), "/books", id())
        val profile = id()
        val invitation = id()
        val expiry = System.currentTimeMillis() + 600_000L
        val pair = KeyPair.genKeyPair(JSch(), KeyPair.ECDSA, 256)
        val code = try {
            val digest = MessageDigest.getInstance("SHA-256").digest(pair.publicKeyBlob)
            // Independent v4 wire fixture, in canonical field order.
            val header = buildJsonObject {
                put("accessModel", "users-v1")
                put("accessRevision", 1)
                put("account", binding.account)
                put("autoConfirm", true)
                put("expiresAtMillis", expiry)
                put("host", binding.host)
                put("hostFingerprint", binding.fingerprint)
                put("invitationId", invitation)
                put("isOwner", owner)
                put("issuerId", if (fromOwner) "admin" else id())
                put("libraryId", binding.libraryId)
                put("port", binding.port)
                put("profileId", profile)
                put("role", role)
                put("root", binding.root)
                put("rootId", "17-31")
                put("schema", 4)
                put("temporaryFingerprint", "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest))
            }.toString().encodeToByteArray()
            val buffer = object : ByteArrayOutputStream(2564) {
                override fun close() = buf.fill(0)
            }
            buffer.use {
                DataOutputStream(it).writeInt(header.size)
                it.write(header)
                pair.writePrivateKey(it)
                val wire = it.toByteArray()
                try { CloudInviteCode.encode(wire) } finally { wire.fill(0) }
            }
        } finally {
            pair.dispose()
        }
        val side = code.size * 5
        val rotated = code.use {
            ByteArray(side * side) { i ->
                if (code[i / side / 5, (side - 1 - i % side) / 5]) 0 else -1
            }
        }
        val scanned = try { requireNotNull(CloudInviteCode.scan(rotated, side)) } finally { rotated.fill(0) }
        OwnerJoin.parse(scanned).use {
            assertTrue(scanned.all { byte -> byte == 0.toByte() })
            assertEquals(binding, it.binding)
            assertEquals(profile, it.profileId)
            assertEquals("17-31", it.rootId)
            assertEquals(invitation, it.invitationId)
            assertEquals(expiry, it.expiresAtMillis)
            assertEquals(role, it.role)
            assertEquals(owner, it.ownerProfile)
            assertTrue(it.singleScan)
            assertEquals(1L, it.accessRevision)
        }
    }
}
