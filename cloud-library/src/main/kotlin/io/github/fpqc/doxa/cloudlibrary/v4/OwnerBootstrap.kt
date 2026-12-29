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
}

private fun GateStatus.snapshot(): OwnerStatus {
    if (fallback) throw SetupFailure("This library is in owner SFTP fallback. Finish the handoff before changing access.")
    return OwnerStatus(owner.binding, owner.profileId, rootId, revision, gated)
}

/**
 * Consume a fresh pinned Full-access connection. The caller controls the interactive authorization
 * window and must close this session on exit. No installation, SSH key edit or SFTP fallback here.
 */
fun RemoteSetup.ownerAdmin(binding: Binding, fullAccessApproved: Boolean): OwnerBootstrap {
    if (!fullAccessApproved) throw SetupFailure("Approve Full-access setup before managing this library.")
    require(endpoint == binding)
    binding.checkLinkEndpoint()
    commandPath(binding.root)
    return OwnerBootstrap(gateAdmin(), binding)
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

    /**
     * Initial handoff only. Retry with the original device and reviewed snapshot after either
     * grant or activation loses its reply. Never create another grant on an already gated root.
     * The server owner still installs device.line(home) and verifies with the restricted key.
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
        val row = RosterEntry(grant.owner, grant.rootId, grant.grantId, grant.fingerprint, false)
        val entries = admin.roster()
        if (status.gated) {
            if (row !in entries)
                throw SetupFailure("The gate is active. Link this device from an owner device or use recovery.")
            return current(active).snapshot()
        }
        if (entries.any { it != row && (!it.revoked || it.fingerprint == row.fingerprint || it.grantId == row.grantId) })
            throw SetupFailure("Another grant conflicts with this device. Review the roster before retrying.")
        current(expected)
        if (row !in entries) require(admin.grant(grant) == status)
        val activated = admin.activate(status, grant, exclusive)
        require(activated.snapshot() == active)
        require(row in admin.roster())
        return current(active).snapshot()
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
        val row = RosterEntry(status.owner, status.rootId, device.grantId, device.fingerprint, false)
        require(row in admin.roster())
        return current(recovered.snapshot(), allowNewer = true).snapshot()
    }

    /** Retry a lost reply with the same saved plan. Only the matching admin receipt can resume it. */
    @Synchronized fun assignReader(
        plan: ReaderAssignment, comparedFingerprint: String, confirmed: Boolean,
    ): ReaderDevice {
        require(confirmed && comparedFingerprint == plan.request.fingerprint)
        val status = current(plan.expected, allowNewer = true)
        requireClean(status.snapshot())
        val device = plan.device
        val grant = device.grant
        val assigned = admin.assign(grant, plan.request.label, createProfile = true, confirmed = true)
        val row = RosterEntry(grant.owner, grant.rootId, grant.grantId, grant.fingerprint, false, grant.role)
        require(row in admin.roster())
        current(assigned.snapshot(), allowNewer = true)
        return device
    }

    /** Adds only the approved public key. The new administrator must still prove a fresh sign-in. */
    @Synchronized fun addAdministrator(
        expected: OwnerStatus, request: AdministratorRequest, approver: OwnerDevice,
        approvedFingerprint: String, confirmed: Boolean, exclusive: Boolean,
        guard: () -> Unit = {},
    ) {
        require(confirmed && exclusive && expected.gated && approvedFingerprint == request.fingerprint)
        checkDevice(expected, approver)
        checkDevice(expected, request.device)
        requireClean(expected)
        fun validate() {
            val live = current(expected, allowNewer = true).snapshot()
            requireClean(live)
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
