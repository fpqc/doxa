package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import java.util.UUID
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

enum class HandoffPhase { SHARING, WITHDRAWN, PERSONAL }
enum class HandoffAction { WITHDRAW, UNINSTALL, REINSTALL, REACTIVATE }

/** The persisted ticket contains public evidence only. Never save a grant, secret or approval. */
class HandoffReview internal constructor(
    val device: OwnerDevice, val phase: HandoffPhase, val revision: Long,
    val home: String, internal val artifact: Artifact?, internal val plan: Withdrawal,
    internal val receipt: OwnerFallback?, val users: List<LibraryUser>, internal val roster: List<RosterEntry>,
) {
    val devices get() = roster.map(::OwnerGrant)
    val ticket get() = Json.encodeToString(plan)
    val handoffId get() = plan.handoffId
    val gatePath get() = "$home/$GATE"
    val profileKey get() = ProfileReader.key(ProfileAccess(plan.owner, "manager", null, plan.rootId, plan.handoffId))

    internal fun checkSame(live: HandoffReview) {
        if (phase != live.phase || revision != live.revision || home != live.home || artifact != live.artifact ||
            plan != live.plan || receipt != live.receipt || users != live.users || roster != live.roster)
            throw SetupFailure("The library or installed helper changed. Review the handoff again.")
    }
}

/** Also works from a second paired Owner phone. The live header must authorize the receipt. */
internal fun Host.withdrawnInterval(device: OwnerDevice): OwnerFallback {
    return withdrawnInterval(device.grant.owner, device.rootId)
}

internal fun Host.withdrawnInterval(owner: OwnerIdentity, rootId: String): OwnerFallback {
    val root = owner.binding.root
    val header = requireNotNull(storeHeader(root, fallback = true))
    require(header.text("access") == "fallback")
    val id = header.text("handoffId")
    require(uuidName.matches(id) && id[14] == '4')
    val path = "$root/handoffs/$id.json"
    require(stat(path)?.regular == true)
    val start = decode(get(path).use { it.bounded(65536) }).long("revision")
    val plan = Withdrawal(owner, rootId, start, id, header.text("rosterDigest"))
    return OwnerFallback(plan, header.text("gateId")).also { it.checkEvidence(this) }
}

private fun RemoteSetup.artifact(): Artifact {
    val machine = host.execute("uname -m", byteArrayOf().inputStream()) { it.bounded(65) }
    return bundle.artifact(Architecture.detect(machine))
}

private fun RemoteSetup.review(device: OwnerDevice, pending: String?): HandoffReview {
    require(device.binding == endpoint)
    commandPath(endpoint.root)
    val home = commandPath(host.home)
    val uid = Installer(host, bundle, endpoint.root).checkTree(false)
    val path = "$home/$GATE"
    val saved = pending?.let { Json.decodeFromString<Withdrawal>(it) }
    val owner = device.grant.owner
    require(saved == null || saved.owner == owner && saved.rootId == device.rootId)
    if (host.stat(path) == null) {
        host.requireHelperAbsent()
        val receipt = host.withdrawnInterval(device)
        val revision = requireNotNull(host.stat(endpoint.root + "/revision")).size
        return HandoffReview(device, HandoffPhase.PERSONAL, revision, home, null, receipt.plan, receipt,
            emptyList(), emptyList())
    }
    val artifact = artifact()
    require(host.matches(path, artifact, uid))
    val gate = GateAdmin(host, endpoint)
    val status = gate.inspect()
    require((status.gated || status.fallback) && status.owner == owner && status.rootId == device.rootId)
    if (status.revision % 2L != 0L) throw SetupFailure("A change is unfinished. Reconnect the last writing device first.")
    val roster = gate.roster()
    if (roster.none { it.matches(device.grant) })
        throw SetupFailure("This phone’s reading key is no longer active. Recover owner access before switching writers.")
    val users = gate.users()
    val digest = gate.reviewedDigest(status, roster, users)
    val interval = if (status.fallback) host.withdrawnInterval(device) else null
    // A changed roster or revision invalidates a previous consent. A new review can start
    // another plan, but changeHandoff still checks the exact snapshot before any write.
    val retry = saved?.takeIf { it.revision == status.revision && it.rosterDigest == digest }
    val plan = interval?.plan ?: retry ?: Withdrawal(owner, device.rootId, status.revision,
        UUID.randomUUID().toString(), digest)
    if (plan.rosterDigest != digest || gate.inspect() != status)
        throw SetupFailure("The reviewed revision or user list changed. Inspect the library before starting another handoff.")
    return HandoffReview(device, if (status.gated) HandoffPhase.SHARING else HandoffPhase.WITHDRAWN,
        status.revision, home, artifact, plan, interval, users, roster)
}

/** Use a fresh, pinned Owner key connection for each review and each separately confirmed action. */
fun RemoteSetup.reviewHandoff(device: OwnerDevice, pending: String?, fullAccessApproved: Boolean): HandoffReview =
    inspectHandoff {
        require(fullAccessApproved)
        review(device, pending)
    }

fun RemoteSetup.changeHandoff(expected: HandoffReview, action: HandoffAction, fullAccessApproved: Boolean,
                              exclusive: Boolean, recheck: () -> Unit): Unit = inspectHandoff {
    require(fullAccessApproved && exclusive)
    val current = review(expected.device, expected.ticket)
    expected.checkSame(current)
    val gate = GateAdmin(host, endpoint)
    val plan = current.plan
    val receipt = current.receipt
    require(current.revision % 2L == 0L)
    recheck()
    when (action) {
        HandoffAction.WITHDRAW -> {
            require(current.phase == HandoffPhase.SHARING)
            gate.withdraw(plan, confirmed = true, exclusive = true).checkEvidence(host)
        }
        HandoffAction.UNINSTALL -> {
            require(current.phase == HandoffPhase.WITHDRAWN)
            val uid = Installer(host, bundle, endpoint.root).checkTree(false)
            if (host.list(current.gatePath.substringBeforeLast('/')) != listOf("gate"))
                throw SetupFailure("Other helper files are present. Check the SSH account before removing Cloud Librarian.")
            require(host.matches(current.gatePath, requireNotNull(current.artifact), uid))
            requireNotNull(receipt).checkEvidence(host)
            recheck()
            host.remove(current.gatePath, false)
            receipt.checkStore(host)
        }
        HandoffAction.REINSTALL -> {
            require(current.phase == HandoffPhase.PERSONAL)
            val artifact = artifact()
            // Check staged work and the clean revision before putting any executable back.
            requireNotNull(receipt).checkStore(host)
            FallbackHost(host, receipt).checkStaging()
            require(host.stat(endpoint.root + "/revision")?.size == current.revision)
            recheck()
            OwnerPlan(endpoint, plan.owner.profileId, false, false, current.home, artifact,
                Approval.INSTALL, warning = false, mayDeclineInstall = false).install(host, bundle)
            require(gate.inspect() == GateStatus(plan.owner, plan.rootId, current.revision, gated = false, fallback = true))
            receipt.checkEvidence(host)
        }
        HandoffAction.REACTIVATE -> {
            require(current.phase == HandoffPhase.WITHDRAWN)
            gate.reactivate(requireNotNull(receipt), current.revision, current.roster, confirmed = true, writersClosed = true)
            Unit
        }
    }
}

fun RemoteSetup.openHandoff(expected: HandoffReview, prior: ConnectionState, recovery: Map<String, JsonObject>,
                            fullAccessApproved: Boolean, exclusive: Boolean): ProfileProvider {
    require(fullAccessApproved && exclusive && expected.phase == HandoffPhase.PERSONAL)
    require(prior.readerRole == null && prior.binding == expected.device.binding &&
        prior.profileId == expected.device.profileId && prior.rootId == expected.device.rootId)
    val continuing = prior.mode == Mode.SFTP && prior.profileKey == expected.profileKey
    require(continuing || (prior.mode == Mode.RESTRICTED && prior.grantId == expected.device.grantId &&
        prior.grantFingerprint == expected.device.fingerprint))
    require(recovery.isEmpty() || continuing && recovery.size == 1)
    val live = reviewHandoff(expected.device, expected.ticket, fullAccessApproved)
    expected.checkSame(live)
    val receipt = requireNotNull(live.receipt)
    val work = recovery.entries.singleOrNull()?.let { FallbackPublication(receipt, it.key, it.value) }
    return ownerFallback(receipt, fullAccessApproved, exclusive, work)
}

fun RemoteProvider.finishHandoff(): Long = (this as OwnerLibrary).finishFallback()
