package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.SshSigner
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import io.github.fpqc.doxa.cloudlibrary.v3.canonical
import io.github.fpqc.doxa.cloudlibrary.v3.decode
import io.github.fpqc.doxa.cloudlibrary.v3.sha
import io.github.fpqc.doxa.cloudlibrary.v3.uuidName
import java.nio.ByteBuffer
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A public, local pairing challenge. Scanning it never opens a session or creates a grant. */
@Serializable
data class OwnerKeyInvitation private constructor(
    private val schema: Int,
    private val kind: String,
    val issuer: OwnerDevice,
    val invitationId: String,
    val expiresAtMillis: Long,
    val linkedUpgrade: Boolean = false,
) {
    init {
        require(schema == 4 && kind == "ownerKeyInvitation")
        require(uuidName.matches(invitationId) && invitationId[14] == '4')
        require(expiresAtMillis > LIFETIME)
    }

    private fun header() = Json.encodeToJsonElement(serializer(), this).canonical()

    internal fun digest() = header().sha()

    fun checkLinkedRecipient(recipient: OwnerDevice) {
        checkFresh()
        if (!linkedUpgrade || issuer.binding != recipient.binding || issuer.rootId != recipient.rootId ||
            issuer.profileId != recipient.profileId || issuer.grantId == recipient.grantId ||
            issuer.fingerprint == recipient.fingerprint)
            throw SetupFailure("Scan Add an Owner key on another Owner phone linked to this library.")
    }

    fun checkFresh() = checkTime(System.currentTimeMillis())

    internal fun checkTime(now: Long) {
        if (now < expiresAtMillis - LIFETIME - 60_000L)
            throw SetupFailure("This invitation is dated in the future. Check automatic time on both phones.")
        if (now >= expiresAtMillis)
            throw SetupFailure("This invitation expired. Show a new Owner invitation on the approving phone.")
    }

    fun render(draw: (ByteArray) -> Unit) {
        checkFresh()
        drawFrame(header(), MARKER, draw)
    }

    fun request(signer: SshSigner, keyId: String, label: String): OwnerKeyReply {
        checkFresh()
        require(!linkedUpgrade)
        return OwnerKeyReply.issue(this, signer, keyId, label)
    }

    companion object {
        private const val LIFETIME = 10 * 60_000L
        // The scanner expects a length-prefixed header and a nonempty binary payload.
        private val MARKER = "Doxa/owner-key-invitation/v4".encodeToByteArray()

        fun create(issuer: OwnerDevice, linkedUpgrade: Boolean = false) = OwnerKeyInvitation(4, "ownerKeyInvitation", issuer,
            UUID.randomUUID().toString(), System.currentTimeMillis() + LIFETIME, linkedUpgrade)

        /** Dispatch only. parse() still checks the complete header and consumes the input. */
        fun recognizes(frame: ByteArray): Boolean {
            if (frame.size !in (5 + MARKER.size)..(4 + MAX_HEADER + MARKER.size)) return false
            val start = frame.size - MARKER.size
            return ByteBuffer.wrap(frame).int == start - 4 && MARKER.indices.all { frame[start + it] == MARKER[it] }
        }

        fun parse(frame: ByteArray): OwnerKeyInvitation = consumeFrame(frame,
            "Invalid Owner invitation. Open a new invitation on the approving phone and scan it again.") { header, payload ->
            require(payload.contentEquals(MARKER))
            Json.decodeFromJsonElement(serializer(), decode(header)).also {
                require(header.contentEquals(it.header()))
                it.checkFresh()
            }
        }
    }
}

/** Proof of possession of a fresh Owner key. The issuer still approves the exact key interactively. */
class OwnerKeyReply private constructor(private val claim: Claim, private val signature: ByteArray) {
    val invitation get() = claim.invitation
    val label get() = claim.label
    val keyId get() = claim.keyId
    val publicData get() = claim.publicData
    val fingerprint get() = claim.fingerprint

    @Serializable
    internal class Claim(
        val schema: Int, val kind: String, val invitation: OwnerKeyInvitation,
        val keyId: String, val label: String, val publicData: String,
    ) {
        @kotlinx.serialization.Transient val fingerprint = deviceFingerprint(publicData)

        init {
            require(schema == 4 && kind == "ownerKeyReply" && !invitation.linkedUpgrade)
            require(uuidName.matches(keyId) && keyId[14] == '4')
            require(fingerprint != invitation.issuer.fingerprint)
            checkDeviceLabel(label)
        }

        fun header() = Json.encodeToJsonElement(serializer(), this).canonical().also {
            require(it.size in 1..MAX_HEADER)
        }

        fun signingInput() = "Doxa/owner-key-reply/v4\u0000".encodeToByteArray() + header()
    }

    init {
        verifyOwnerProof(publicData, claim.signingInput(), signature)
    }

    fun render(draw: (ByteArray) -> Unit) {
        invitation.checkFresh()
        drawFrame(claim.header(), signature, draw)
    }

    internal fun validate(approver: OwnerDevice, status: OwnerStatus, roster: List<OwnerGrant>) {
        invitation.checkFresh()
        if (approver != invitation.issuer || status.binding != approver.binding ||
            status.profileId != approver.profileId || status.rootId != approver.rootId ||
            !status.gated || status.revision < 0 || status.revision % 2L != 0L)
            throw SetupFailure("The library or approving device changed. Refresh the library and issue a new invitation.")
        val grant = roster.singleOrNull { it.grantId == approver.grantId || it.fingerprint == approver.fingerprint }
        if (grant == null || grant.revoked || !grant.isOwner || grant.entry.owner != approver.grant.owner ||
            grant.entry.rootId != approver.rootId || grant.grantId != approver.grantId ||
            grant.fingerprint != approver.fingerprint)
            throw SetupFailure("This device needs an active Owner link. Check Manage access before inviting another phone.")
        if (roster.any { it.fingerprint == fingerprint })
            throw SetupFailure("This key belongs to a restricted device. Generate a new Owner key on the new phone.")
    }

    companion object {
        internal fun issue(invitation: OwnerKeyInvitation, signer: SshSigner, keyId: String, label: String): OwnerKeyReply {
            val data = Base64.getEncoder().encodeToString(signer.identity().publicKeyBlob)
            val claim = Claim(4, "ownerKeyReply", invitation, keyId, label, data)
            return OwnerKeyReply(claim, signer.signOwnerKeyReply(claim)).also { invitation.checkFresh() }
        }

        fun parse(frame: ByteArray, expected: OwnerKeyInvitation): OwnerKeyReply = consumeFrame(frame,
            "Invalid Owner key reply. Show the code on the new phone and scan it again.") { header, signature ->
            val claim = Json.decodeFromJsonElement(Claim.serializer(), decode(header))
            require(header.contentEquals(claim.header()))
            expected.checkFresh()
            if (claim.invitation != expected)
                throw SetupFailure("This reply belongs to a different invitation. Scan the current invitation on the new phone.")
            OwnerKeyReply(claim, signature)
        }
    }
}

private const val MAX_HEADER = 2048

private fun drawFrame(header: ByteArray, payload: ByteArray, draw: (ByteArray) -> Unit) {
    require(header.size in 1..MAX_HEADER)
    val frame = ByteBuffer.allocate(4 + header.size + payload.size)
        .putInt(header.size).put(header).put(payload).array()
    try { draw(frame) } finally { frame.fill(0) }
}

private inline fun <T> consumeFrame(frame: ByteArray, message: String, parse: (ByteArray, ByteArray) -> T): T = try {
    val input = ByteBuffer.wrap(frame)
    val size = input.int
    require(size in 1..MAX_HEADER && input.remaining() - size in 1..72)
    val header = ByteArray(size).also { input.get(it) }
    parse(header, ByteArray(input.remaining()).also { input.get(it) })
} catch (e: SetupFailure) {
    throw e
} catch (_: Exception) {
    throw SetupFailure(message)
} finally {
    frame.fill(0)
}
