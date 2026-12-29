package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.SshSigner
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import io.github.fpqc.doxa.cloudlibrary.v3.canonical
import io.github.fpqc.doxa.cloudlibrary.v3.decode
import io.github.fpqc.doxa.cloudlibrary.v3.hashName
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.bouncycastle.asn1.ASN1Sequence
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.asn1.x9.X9ObjectIdentifiers

/**
 * The requesting phone's restricted owner key signs the proposed, independent Full-access key.
 * A valid signature proves possession only. The approver must check both grants against the live
 * roster in the separately authenticated Full-access session before changing server access.
 */
class AdministratorRequest private constructor(private val claim: Claim, private val signature: ByteArray) {
    val device get() = claim.device
    val publicData get() = claim.publicData
    val fingerprint get() = claim.fingerprint
    val expiresAtMillis get() = claim.issuedAtMillis + LIFETIME

    @Serializable
    internal class Claim(
        val schema: Int, val kind: String, val device: OwnerDevice,
        val publicData: String, val issuedAtMillis: Long,
        val invitationDigest: String? = null,
    ) {
        @kotlinx.serialization.Transient val fingerprint = deviceFingerprint(publicData)

        init {
            require(schema == 4 && kind == KIND && issuedAtMillis in 1..(Long.MAX_VALUE - LIFETIME))
            require(invitationDigest == null || hashName.matches(invitationDigest))
            require(fingerprint != device.fingerprint)
        }

        fun header(): ByteArray = Json.encodeToJsonElement(Claim.serializer(), this).canonical().also {
            require(it.size in 1..MAX_HEADER)
        }

        // Never sign unframed QR input or an SSH authentication packet.
        fun signingInput() = "Doxa/administrator-request/v4\u0000".encodeToByteArray() + header()
    }

    init {
        verifyOwnerProof(device.publicData, claim.signingInput(), signature)
    }

    fun checkFresh() = checkTime(System.currentTimeMillis())

    internal fun checkTime(now: Long) {
        if (now < claim.issuedAtMillis - CLOCK_SKEW)
            throw SetupFailure("The request is dated in the future. Check automatic time on both phones and reopen the code.")
        if (now >= expiresAtMillis)
            throw SetupFailure("This administrator code expired. Reopen it on the requesting phone and scan the new code.")
    }

    fun checkInvitation(invitation: OwnerKeyInvitation) {
        invitation.checkLinkedRecipient(device)
        if (claim.invitationDigest != invitation.digest())
            throw SetupFailure("This reply belongs to a different invitation. Scan the current invitation on the linked phone first.")
        checkApprover(invitation.issuer)
    }

    fun checkApprover(approver: OwnerDevice) {
        checkFresh()
        if (approver.binding != device.binding || approver.profileId != device.profileId ||
            approver.rootId != device.rootId)
            throw SetupFailure("Open the same Cloud Library and owner profile on both phones before scanning.")
        if (approver.grantId == device.grantId || approver.fingerprint == device.fingerprint ||
            approver.fingerprint == fingerprint)
            throw SetupFailure("Scan the administrator request from a different linked owner phone.")
    }

    fun validate(approver: OwnerDevice, status: OwnerStatus, roster: List<OwnerGrant>) {
        checkApprover(approver)
        if (!status.gated || status.binding != device.binding || status.profileId != device.profileId ||
            status.rootId != device.rootId || status.revision < 0 || status.revision % 2L != 0L)
            throw SetupFailure("The library changed or has an unfinished operation. Refresh it before approving access.")
        fun active(phone: OwnerDevice): Boolean {
            val grant = roster.singleOrNull { it.grantId == phone.grantId || it.fingerprint == phone.fingerprint }
                ?: return false
            return !grant.revoked && grant.isOwner && grant.entry.owner == phone.grant.owner &&
                grant.entry.rootId == phone.rootId && grant.grantId == phone.grantId &&
                grant.fingerprint == phone.fingerprint
        }
        if (!active(device) || !active(approver))
            throw SetupFailure("Both phones need active owner access. Check the devices in Manage access and link again.")
        if (roster.any { it.fingerprint == fingerprint })
            throw SetupFailure("This key belongs to a restricted device. Generate a new Full-access key on the requesting phone.")
    }

    fun render(draw: (ByteArray) -> Unit) {
        val header = claim.header()
        val frame = ByteBuffer.allocate(4 + header.size + signature.size)
            .putInt(header.size).put(header).put(signature).array()
        try { draw(frame) } finally { frame.fill(0) }
    }

    companion object {
        private const val KIND = "administratorRequest"
        private const val MAX_HEADER = 2048
        private const val LIFETIME = 10 * 60_000L
        private const val CLOCK_SKEW = 60_000L
        private val SIGNATURE_BYTES = 8..72

        internal fun issue(device: OwnerDevice, signer: SshSigner, publicData: String,
                           invitation: OwnerKeyInvitation?): AdministratorRequest {
            invitation?.checkLinkedRecipient(device)
            val claim = Claim(4, KIND, device, publicData, System.currentTimeMillis(), invitation?.digest())
            return AdministratorRequest(claim, signer.signAdministratorRequest(claim))
        }

        /** Consume a single, strictly canonical request. Never trust or connect to a scanned endpoint. */
        fun parse(frame: ByteArray): AdministratorRequest = try {
            val buffer = ByteBuffer.wrap(frame)
            val size = buffer.int
            require(size in 1..MAX_HEADER && buffer.remaining() - size in SIGNATURE_BYTES)
            val header = ByteArray(size).also { buffer.get(it) }
            val claim = Json.decodeFromJsonElement(Claim.serializer(), decode(header))
            require(header.contentEquals(claim.header()))
            AdministratorRequest(claim, ByteArray(buffer.remaining()).also { buffer.get(it) }).also { it.checkFresh() }
        } catch (e: SetupFailure) {
            throw e
        } catch (_: Exception) {
            throw SetupFailure("Invalid administrator request. Reopen the code on the linked owner phone and scan it again.")
        } finally {
            frame.fill(0)
        }
    }
}

/** Both enrollment flows validate a canonical P-256 SSH key before checking a domain-bound proof. */
internal fun verifyOwnerProof(publicData: String, input: ByteArray, signature: ByteArray) {
    require(signature.size in 8..72)
    require(ASN1Sequence.getInstance(signature).getEncoded("DER").contentEquals(signature))
    // The typed claim already validated the entire nistp256 SSH blob and its uncompressed point.
    val blob = Base64.getDecoder().decode(publicData)
    val algorithm = AlgorithmIdentifier(X9ObjectIdentifiers.id_ecPublicKey, X9ObjectIdentifiers.prime256v1)
    val spki = SubjectPublicKeyInfo(algorithm, blob.copyOfRange(blob.size - 65, blob.size))
    val ownerKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(spki.encoded))
    require(Signature.getInstance("SHA256withECDSA").run {
        initVerify(ownerKey)
        update(input)
        verify(signature)
    })
}
