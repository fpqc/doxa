package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v3.RemoteSetup
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import java.io.Closeable
import kotlinx.serialization.Serializable

/** The public fields an owner reviews. Only inspect() can refresh this snapshot. */
@Serializable
data class OwnerStatus(
    val binding: Binding,
    val profileId: String,
    val rootId: String,
    val revision: Long,
    val gated: Boolean,
)

/** Carry the original endpoint and roster identity back to the server on confirmation. */
class OwnerGrant internal constructor(internal val entry: RosterEntry) {
    val profileId get() = entry.owner.profileId
    val grantId get() = entry.grantId
    val fingerprint get() = entry.fingerprint
    val role get() = entry.role
    val revoked get() = entry.revoked
    val isOwner get() = entry.isOwner
    val accessRevision get() = entry.accessRevision
    val label get() = entry.label
    val enrolledAtMillis get() = entry.enrolledAtMillis
    val issuer get() = entry.issuer
}

private fun GateStatus.snapshot(): OwnerStatus {
    if (fallback) throw SetupFailure("This library is in owner SFTP fallback. Finish the handoff before changing access.")
    return OwnerStatus(owner.binding, owner.profileId, rootId, revision, gated)
}

/**
 * Consume a fresh pinned Full-access connection. The caller controls the interactive authorization
 * window and must close this session on exit. Key edits can install only the approved standalone utility.
 */
fun RemoteSetup.ownerAdmin(binding: Binding, fullAccessApproved: Boolean, installApproved: Boolean = false): OwnerBootstrap {
    if (!fullAccessApproved) throw SetupFailure("Approve Full-access setup before managing this library.")
    require(endpoint == binding)
    binding.checkLinkEndpoint()
    commandPath(binding.root)
    return OwnerBootstrap(gateAdmin(installApproved), binding)
}

class OwnerBootstrap internal constructor(
    private val admin: GateAdmin,
    private val binding: Binding,
) : Closeable {
    private var closed = false

    private fun live(): GateStatus {
        check(!closed)
        return admin.inspect()
    }

    private fun current(expected: OwnerStatus, allowNewer: Boolean = false): GateStatus {
        require(expected.binding == binding)
        val status = live()
        val accepted = if (allowNewer && status.revision >= expected.revision)
            expected.copy(revision = status.revision) else expected
        if (status.snapshot() != accepted)
            throw SetupFailure("The library changed. Inspect it again before approving this operation.")
        return status
    }

    private fun requireClean(expected: OwnerStatus) {
        if (expected.revision % 2L != 0L)
            throw SetupFailure("An unfinished library change is pending. Reconcile it before setting up devices.")
    }

    private fun checkDevice(expected: OwnerStatus, device: OwnerDevice) {
        require(expected.binding == binding && device.binding == binding &&
            expected.profileId == device.profileId && expected.rootId == device.rootId)
    }

    @Synchronized fun inspect(): OwnerStatus = live().snapshot()

    /** Persist both UUIDs before the first call. Inspect the same binding after a lost reply. */
    @Synchronized fun initialize(profileId: String, approved: Boolean): OwnerStatus {
        require(approved)
        check(!closed)
        val owner = OwnerIdentity(binding, profileId)
        val created = admin.initialize(owner)
        return current(created.snapshot()).snapshot()
    }

    @Synchronized fun roster(expected: OwnerStatus): List<OwnerGrant> {
        val start = current(expected, allowNewer = true)
        val grants = admin.roster()
        current(start.snapshot(), allowNewer = true)
        return grants.map(::OwnerGrant)
    }

    @Synchronized fun users(expected: OwnerStatus): List<LibraryUser> {
        val start = current(expected, allowNewer = true)
        val users = admin.users()
        current(start.snapshot(), allowNewer = true)
        return users
    }

    /** Null role revokes the user. Keep the operation ID and original snapshot across retries. */
    @Synchronized fun changeUser(expected: OwnerStatus, user: LibraryUser, role: String?,
                                 operationId: String, confirmed: Boolean): OwnerStatus {
        require(confirmed && expected.gated && expected.profileId != user.profileId &&
            expected.binding == user.binding && expected.rootId == user.rootId)
        current(expected, allowNewer = true)
        val changed = admin.changeUser(user, role, operationId, confirmed)
        return current(changed.snapshot(), allowNewer = true).snapshot()
    }

    /**
     * Initial handoff only. Retry with the original device and reviewed snapshot after either
     * grant or activation loses its reply. Never create another grant on an already gated root.
     * The account may then install the companion or export the same line for manual installation.
     */
    @Synchronized fun activate(
        expected: OwnerStatus, device: OwnerDevice, approved: Boolean, exclusive: Boolean,
    ): OwnerStatus {
        require(approved && exclusive)
        checkDevice(expected, device)
        requireClean(expected)
        val status = live()
        val active = expected.copy(gated = true)
        if (status.snapshot() != expected && status.snapshot() != active)
            throw SetupFailure("The library changed. Inspect it before activating this device.")
        val grant = device.grant
        val entries = admin.roster()
        if (status.gated) {
            if (entries.none { it.matches(grant) })
                throw SetupFailure("The gate is active. Link this device from an owner device or use recovery.")
            return current(active).snapshot()
        }
        if (entries.any { !it.matches(grant) && (!it.revoked || it.fingerprint == grant.fingerprint || it.grantId == grant.grantId) })
            throw SetupFailure("Another grant conflicts with this device. Review the roster before retrying.")
        current(expected)
        if (entries.none { it.matches(grant) }) require(admin.grant(grant) == status)
        val activated = admin.activate(status, grant, exclusive)
        require(activated.snapshot() == active)
        require(admin.roster().any { it.matches(grant) })
        return current(active).snapshot()
    }

    /** Authorize only this phone's first device line, rechecking the roster under the account lock. */
    @Synchronized fun installCompanion(expected: OwnerStatus, device: OwnerDevice, home: String,
                                       confirmed: Boolean, guard: () -> Unit = {}) {
        require(confirmed && expected.gated)
        checkDevice(expected, device)
        commandPath(home)
        fun validate() {
            val live = current(expected, allowNewer = true).snapshot()
            requireClean(live)
            require(roster(live).any { it.entry.matches(device.grant) })
            guard()
        }
        validate()
        admin.installCompanion(expected, device, home, ::validate)
    }

    /** Explicit opt-in for the Doxa section of the account’s SSH key file. */
    @Synchronized fun enableLinks(expected: OwnerStatus, approved: Boolean, exclusive: Boolean): OwnerStatus {
        require(approved && exclusive && expected.gated)
        requireClean(expected)
        return admin.enableLinks(current(expected), exclusive).snapshot()
    }

    /** Existing managed accounts only. Reuse the same grant, key and label after a lost reply. */
    @Synchronized fun recover(
        expected: OwnerStatus, device: OwnerDevice, label: String, approved: Boolean,
    ): OwnerStatus {
        require(approved && expected.gated)
        checkDevice(expected, device)
        checkDeviceLabel(label)
        requireClean(expected)
        val status = current(expected)
        val recovered = admin.recover(device.grant, label, approved)
        require(admin.roster().any { it.matches(device.grant) })
        return current(recovered.snapshot(), allowNewer = true).snapshot()
    }

    /** Save the invitation ID first. A lost QR cannot be redisplayed, but it can be cancelled. */
    @Synchronized fun inviteReader(
        expected: OwnerStatus, invitationId: String, displayName: String, role: String,
        existing: LibraryUser?, approved: Boolean, draw: (ByteArray) -> Unit,
    ): OwnerInvitation {
        require(approved && expected.gated)
        val status = current(expected, allowNewer = true)
        requireClean(status.snapshot())
        return admin.inviteReader(status, invitationId, displayName, role, existing).use { ticket ->
            ticket.render(draw)
            OwnerInvitation(LinkReceipt(ticket.link, LinkState.ISSUED, null))
        }
    }

    @Synchronized fun readerInvitations(expected: OwnerStatus) =
        admin.readerInvitations(current(expected, allowNewer = true))

    @Synchronized fun readerInvitation(expected: OwnerStatus, invitationId: String): OwnerInvitation =
        OwnerInvitation(admin.readerInvitation(current(expected, allowNewer = true), invitationId))

    @Synchronized fun cancelReaderInvitation(expected: OwnerStatus, invitationId: String): OwnerInvitation =
        OwnerInvitation(admin.cancelReaderInvitation(current(expected, allowNewer = true), invitationId))

    /** Retry a lost reply with the same saved plan. Only the matching admin receipt can resume it. */
    @Synchronized fun assignReader(
        plan: ReaderAssignment, comparedFingerprint: String, confirmed: Boolean,
    ): ReaderDevice {
        require(plan.existing == null)
        return enrollReader(plan, comparedFingerprint, confirmed)
    }

    /** Existing readers retain their role, user ID and history even after loss of all devices. */
    @Synchronized fun recoverReader(
        plan: ReaderAssignment, comparedFingerprint: String, confirmed: Boolean,
    ): ReaderDevice {
        require(plan.existing != null)
        return enrollReader(plan, comparedFingerprint, confirmed)
    }

    private fun enrollReader(plan: ReaderAssignment, comparedFingerprint: String, confirmed: Boolean): ReaderDevice {
        require(confirmed && comparedFingerprint == plan.request.fingerprint)
        val status = current(plan.expected, allowNewer = true)
        requireClean(status.snapshot())
        val device = plan.device
        val grant = device.grant
        val assigned = if (plan.existing == null) {
            admin.assign(grant, plan.request.label, createProfile = true, confirmed = true, displayName = plan.displayName)
        } else {
            admin.recover(grant, plan.request.label, confirmed = true)
        }
        val row = admin.roster().single { it.matches(grant) }
        require(row.role == plan.role && row.accessRevision == device.accessRevision)
        current(assigned.snapshot(), allowNewer = true)
        return device
    }

    /** Install the independent Owner login first. Recovery on the new phone provisions its reader key. */
    @Synchronized fun enrollOwnerKey(
        expected: OwnerStatus, reply: OwnerKeyReply, approver: OwnerDevice,
        approvedFingerprint: String, confirmed: Boolean, exclusive: Boolean,
        guard: () -> Unit = {},
    ) {
        require(confirmed && exclusive && expected.gated && approvedFingerprint == reply.fingerprint)
        checkDevice(expected, approver)
        requireClean(expected)
        fun validate() {
            val live = current(expected, allowNewer = true).snapshot()
            requireClean(live)
            reply.validate(approver, live, roster(live))
            guard()
        }
        validate()
        admin.installOwnerKey(expected, reply, ::validate)
    }

    /** Adds only the approved public key. The new administrator must still prove a fresh sign-in. */
    @Synchronized fun addAdministrator(
        expected: OwnerStatus, request: AdministratorRequest, approver: OwnerDevice,
        approvedFingerprint: String, confirmed: Boolean, exclusive: Boolean,
        invitation: OwnerKeyInvitation, guard: () -> Unit = {},
    ) {
        require(confirmed && exclusive && expected.gated && approvedFingerprint == request.fingerprint)
        checkDevice(expected, approver)
        checkDevice(expected, request.device)
        requireClean(expected)
        fun validate() {
            val live = current(expected, allowNewer = true).snapshot()
            requireClean(live)
            request.checkInvitation(invitation)
            require(invitation.issuer == approver)
            request.validate(approver, live, roster(live))
        }
        validate()
        admin.installAdministrator(expected, request) {
            validate()
            guard()
        }
    }

    /** Retry even if the roster already says revoked. Managed line cleanup may still be pending. */
    @Synchronized fun revoke(expected: OwnerStatus, grant: OwnerGrant, confirmed: Boolean): OwnerStatus {
        require(confirmed)
        val row = grant.entry
        require(row.owner.binding == binding && row.rootId == expected.rootId)
        current(expected, allowNewer = true)
        val revoked = admin.revoke(row)
        require(row.copy(revoked = true) in admin.roster())
        return current(revoked.snapshot(), allowNewer = true).snapshot()
    }

    @Synchronized override fun close() {
        if (!closed) {
            closed = true
            admin.close()
        }
    }
}
