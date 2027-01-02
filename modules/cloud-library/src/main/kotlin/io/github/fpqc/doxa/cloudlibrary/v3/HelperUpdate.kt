package io.github.fpqc.doxa.cloudlibrary.v3

import io.github.fpqc.doxa.cloudlibrary.v4.*
import java.util.UUID
import kotlinx.serialization.json.*

// Only reviewed predecessors with the same withdrawal and reactivation protocol.
private val predecessors = mapOf(
    // 640ab5ab
    "926e2e9e2327c4243dec330be8ea41049f920bee44bdbdcff4475b511aecb2c2" to Architecture.X64,
    "8c33bcf90eaf25f330d5cebb020028d264002cf62391fa69533591a3f1b680e7" to Architecture.ARM64,
    "f4b0179e9a4f8b84633f684ae7591f064389718cececb48caf9f1a9190566534" to Architecture.ARM32,
    // 29b33955
    "15f391bf634011691f19679ac88105938a9ade06ee5c4e594ea5fcdaba4d9e17" to Architecture.X64,
    "e0a784651327d0cb380abf611f40a88558f66dbb84ccf4892a4c7bc58ef7c7a5" to Architecture.ARM64,
    "8fc88424dfdacdbb313d90b8e713cb79b381d9f20af43cc5a63a10aa78dcbe41" to Architecture.ARM32,
    // a8121e91
    "feaea29e3f85377af7fda727776a1a25620d7fe312a815470cd615d897d64e68" to Architecture.X64,
    "bfc894dd0a426f62f4faf8787fb860ac3211653ab75a422b5a6e89798eea8e5a" to Architecture.ARM64,
    "3452af299ad085203101d6fb3cc8de084877bb21faf270f9ff1e5633a5703461" to Architecture.ARM32,
)

internal fun Host.reviewUpdate(target: Artifact, uid: Int, header: JsonObject, owner: OwnerIdentity): HelperUpdate? {
    header.requireUserModel()
    val path = "$home/$GATE"
    val file = stat(path) ?: return HelperUpdate(owner, header.text("rootId"), null,
        if (header.text("access") == "fallback") withdrawnInterval(owner, header.text("rootId")) else null, header)
    if (!file.regular || file.uid != uid || file.mode != 448 || file.size !in 1L..16_777_216L) return null
    val digest = get(path).use { it.bounded(file.size.toInt()) }.sha()
    val paused = header.text("access") == "fallback"
    if (digest == target.digest && !paused) {
        // Read-only probe of the verified current helper. Only an identity denial offers repair.
        try {
            GateAdmin(this, owner.binding).inspect()
            return null
        } catch (e: SetupFailure) {
            if (e.reason != "DENIED") throw e
        }
    }
    if (digest != target.digest && predecessors[digest] != target.architecture) return null
    require(atomicReplace || digest == target.digest)
    val rootId = header.text("rootId")
    val receipt = if (paused) withdrawnInterval(owner, rootId) else null
    return HelperUpdate(owner, rootId, target.copy(size = file.size.toInt(), digest = digest), receipt, header)
}

internal class HelperUpdate(
    private val owner: OwnerIdentity, private val rootId: String, private val old: Artifact?,
    private val paused: OwnerFallback?, private val header: JsonObject,
) {
    fun applyTo(host: Host, bundle: HelperBundle, plan: OwnerPlan, authorize: () -> Unit) {
        authorize()
        val target = requireNotNull(plan.artifact)
        val root = owner.binding.root
        require(host.home == plan.home && host.storeHeader(root, fallback = true) == header)
        require(host.list("$root/staging").isEmpty())
        val uid = Installer(host, bundle, root).checkTree(old == null)
        val path = "${plan.home}/$GATE"
        if (old == null || old.digest == target.digest && paused == null) {
            if (old == null) {
                require(host.stat(path) == null && host.list(path.substringBeforeLast('/')).isEmpty())
                val stage = "${plan.home}/.local/lib/.doxa-update-${UUID.randomUUID()}"
                require(host.stat(stage) == null)
                host.put(stage, bundle.bytes(target).inputStream())
                host.chmod(stage, 448)
                require(host.matches(stage, target, uid))
                authorize()
                host.publish(stage, path)
            }
            require(host.matches(path, target, uid))
            val revision = requireNotNull(host.stat("$root/revision")).size
            require(revision % 2L == 0L)
            if (paused == null) {
                authorize()
                Shell.gateAdmin(host).call("repair", buildJsonObject {
                    put("profileId", owner.profileId)
                    put("previousGate", header.text("gateId"))
                    put("expectedRevision", revision)
                    put("handoffId", UUID.randomUUID().toString())
                    put("exclusive", true)
                    put("confirmed", true)
                }, owner.binding, expectedRootId = rootId)
            }
            val receipt = host.withdrawnInterval(owner, rootId)
            val admin = GateAdmin(host, owner.binding)
            val roster = admin.roster()
            authorize()
            admin.reactivate(receipt, revision, roster, confirmed = true, writersClosed = true)
            require(admin.roster() == roster)
            return
        }
        fun checkOld() {
            require(host.home == plan.home && host.matches(path, old, uid))
            require(host.list("$root/staging").isEmpty())
        }
        checkOld()
        require(host.list(path.substringBeforeLast('/')) == listOf("gate"))
        require(host.storeHeader(root, fallback = true) == header)
        val admin = GateAdmin(host, owner.binding)
        val status = admin.inspect("owner-handoff-v1")
        require(status.owner == owner && status.rootId == rootId && status.revision % 2L == 0L &&
            status.fallback == (paused != null) && status.gated == (paused == null))
        val devices = admin.roster()
        val withdrawal = paused?.plan ?: admin.planWithdrawal(devices)
        require(withdrawal.owner == owner && withdrawal.rootId == rootId &&
            withdrawal.rosterDigest == admin.reviewedDigest(status, devices))
        val stage = "${plan.home}/.local/lib/.doxa-update-${UUID.randomUUID()}"
        val replace = old.digest != target.digest
        if (replace) {
            require(host.atomicReplace && host.stat(stage) == null)
            host.put(stage, bundle.bytes(target).inputStream())
            host.chmod(stage, 448)
            require(host.matches(stage, target, uid))
        }
        checkOld()
        authorize()
        val receipt = paused ?: admin.withdraw(withdrawal, confirmed = true, exclusive = true)
        receipt.checkEvidence(host)
        checkOld()
        require(host.stat("$root/revision")?.size == status.revision)
        if (replace) {
            require(host.matches(stage, target, uid))
            authorize()
            host.rename(stage, path)
        }
        require(host.matches(path, target, uid))
        receipt.checkEvidence(host)
        authorize()
        admin.inspect("owner-handoff-v1")
        admin.reactivate(receipt, status.revision, devices, confirmed = true, writersClosed = true)
        require(admin.inspect().gated && admin.roster() == devices)
    }
}
