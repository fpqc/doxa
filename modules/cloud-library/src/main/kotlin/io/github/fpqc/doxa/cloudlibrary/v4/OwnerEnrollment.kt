package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.SftpLibrary
import io.github.fpqc.doxa.cloudlibrary.SshSigner
import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.io.Closeable
import java.util.Base64

/** Public binding for a restricted owner key. Store outside credential backups, never with a ticket. */
@Serializable
data class OwnerDevice(
    val binding: Binding, val profileId: String, val rootId: String,
    val grantId: String, val publicData: String
) {
    init { binding.checkLinkEndpoint() }

    @Transient internal val grant = GateGrant(OwnerIdentity(binding, profileId), rootId, publicData, grantId)
    val fingerprint get() = grant.fingerprint

    /** For the server owner to install manually when provisioning the first device. */
    fun line(home: String) = grant.line(home)

    internal fun session(signer: SshSigner, queue: TransferQueue = TransferQueue()): RemoteSetup {
        val blob = signer.identity().publicKeyBlob
        if (!blob.contentEquals(Base64.getDecoder().decode(publicData)))
            throw SetupFailure("The saved key does not match this owner device. Select the original key or link again.")
        val b = binding
        return SftpLibrary(b.host, b.port, b.account, b.root, b.fingerprint, "", signer = signer)
            .prepareRemote(HelperBundle { error("No installation during device linking") },
                queue, libraryId = b.libraryId, requireCredential = true)
    }
}

/** A verified server reply. The UI can display a candidate but cannot supply a different one. */
class OwnerInvitation internal constructor(internal val receipt: LinkReceipt) {
    val singleScan get() = receipt.link.singleScan
    val invitationId get() = receipt.link.invitationId
    val expiresAtMillis get() = receipt.link.expiresAtMillis
    val state get() = receipt.state
    val candidate get() = receipt.candidate
}

/** Each action opens a fresh pinned, restricted device session. No admin key or SFTP fallback. */
class OwnerEnrollment private constructor(
    val device: OwnerDevice, private val signer: SshSigner, private val reader: ReaderDevice?
) {
    constructor(device: OwnerDevice, signer: SshSigner) : this(device, signer, null)
    internal constructor(reader: ReaderDevice, signer: SshSigner) : this(
        OwnerDevice(reader.binding, reader.profileId, reader.rootId, reader.grantId, reader.publicData), signer, reader
    )

    private val credential get() = reader?.grant ?: device.grant
    private inline fun <T> restricted(call: (OwnerLinks) -> T): T = device.session(signer).use { setup ->
        setup.openGate(credential).use { gate ->
            if (credential.access != gate.access) throw UserAccessChanged()
            call(gate.links)
        }
    }

    /** The caller owns the returned provider and supplies a queue scoped to this exact device grant. */
    fun openProvider(queue: TransferQueue = TransferQueue()): ProfileProvider {
        if (queue.snapshot().any { it.libraryId != device.binding.libraryId })
            throw SetupFailure("Use the transfer queue for this library and device before connecting.")
        return device.session(signer, queue).use { setup -> setup.openGate(credential) }
    }

    /** Prove the new device key works on a fresh pinned connection after enrollment. */
    fun verify() = restricted { Unit }

    /** Sign a public request locally. Only a separate Full-access login can approve it. */
    fun requestAdministrator(publicData: String, invitation: OwnerKeyInvitation? = null): AdministratorRequest {
        require(reader == null)
        return AdministratorRequest.issue(device, signer, publicData, invitation)
    }

    fun devices(): List<OwnerGrant> = restricted { it.devices().map(::OwnerGrant) }

    fun revoke(grant: OwnerGrant, confirmed: Boolean) {
        require(confirmed && grant.profileId == device.profileId && grant.grantId != device.grantId)
        restricted { it.revoke(grant.entry, confirmed) }
    }

    /** Persist the public ID first. The QR buffer is cleared as soon as draw returns or throws. */
    fun issue(invitationId: String, approved: Boolean, draw: (ByteArray) -> Unit): OwnerInvitation =
        issue(invitationId, approved, singleScan = false, draw = draw)

    fun issue(invitationId: String, approved: Boolean, singleScan: Boolean, draw: (ByteArray) -> Unit): OwnerInvitation {
        require(approved)
        return restricted { links ->
            links.invite(invitationId, approved, singleScan).use { ticket ->
                ticket.render(draw)
                OwnerInvitation(LinkReceipt(ticket.link, LinkState.ISSUED, null))
            }
        }
    }

    fun invitations() = restricted { it.invitations() }
    fun status(invitationId: String) = restricted { OwnerInvitation(it.status(invitationId)) }
    fun cancel(invitationId: String) = restricted { OwnerInvitation(it.cancel(invitationId)) }

    fun confirm(pending: OwnerInvitation, comparedFingerprint: String, confirmed: Boolean): OwnerInvitation {
        require(confirmed && pending.state == LinkState.PENDING && pending.candidate?.fingerprint == comparedFingerprint)
        return restricted { OwnerInvitation(it.confirm(pending.receipt, comparedFingerprint, confirmed)) }
    }
}

/** Single-use QR on the receiving device. Parsing does not connect or create a key. */
class OwnerJoin private constructor(private val ticket: OwnerTicket) : Closeable {
    val binding get() = ticket.link.owner.binding
    val profileId get() = ticket.link.owner.profileId
    val role get() = ticket.link.role
    val ownerProfile get() = ticket.link.isOwner
    val accessRevision get() = ticket.link.accessRevision

    /** Persist a reader invitation as a reader credential, never as a privileged owner binding. */
    fun readerDevice(device: OwnerDevice): ReaderDevice {
        require(!ownerProfile && device.binding == binding && device.rootId == rootId && device.profileId == profileId)
        return ReaderDevice(binding, profileId, rootId, device.grantId, role, device.publicData, accessRevision)
    }
    val rootId get() = ticket.link.rootId
    val singleScan get() = ticket.link.singleScan
    val invitationId get() = ticket.link.invitationId
    val expiresAtMillis get() = ticket.link.expiresAtMillis

    /** Save the new device locally in the callback, after SSH authentication, before submission. */
    fun redeem(approved: Boolean, label: String, newDevice: (OwnerJoin) -> OwnerDevice): OwnerDevice {
        val grant = ticket.redeem(approved, label) {
            val created = newDevice(this)
            if (ownerProfile) created.grant else readerDevice(created).grant
        }.grant
        return OwnerDevice(binding, profileId, rootId, grant.grantId, grant.publicData)
    }

    override fun close() = ticket.close()

    companion object {
        /** Takes ownership of the scanner buffer, including malformed frames. */
        fun parse(frame: ByteArray): OwnerJoin = try {
            OwnerJoin(OwnerTicket.scan(frame))
        } catch (_: Exception) {
            throw SetupFailure("Invalid device invitation. Request a new link.")
        }
    }
}

/** Reject invalid first-device details before requesting an Android Keystore key. */
fun validateOwnerEndpoint(binding: Binding, profileId: String, rootId: String) {
    binding.checkLinkEndpoint()
    commandPath(binding.root)
    OwnerIdentity(binding, profileId)
    require(rootId.matches(Regex("[0-9]+-[0-9]+")))
}
