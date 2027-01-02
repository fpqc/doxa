package io.github.fpqc.doxa.cloudlibrary.v3

import io.github.fpqc.doxa.cloudlibrary.v4.*
import java.util.UUID
import kotlinx.serialization.json.JsonPrimitive

// Only used as a pre-login selection. Resolve through the pinned SSH session before storage access.
const val HOME_LIBRARY = "/~doxa-home~/Library"

internal const val GATE = ".local/lib/doxa-remote/gate"

/** Immutable review of one SSH session. No unverified executable participates in discovery. */
class OwnerPlan internal constructor(
    val binding: Binding, val profileId: String, val createsLibrary: Boolean,
    val gated: Boolean, val home: String, val artifact: Artifact?, val action: Approval,
    val warning: Boolean, val mayDeclineInstall: Boolean, val fallbackReason: String? = null,
    internal val update: HelperUpdate? = null,
) {
    val updatingHelper get() = update != null
    val needsConfirmation get() = action != Approval.SFTP_ONLY || createsLibrary || warning

    internal fun prepareFolder(host: Host) {
        if (!createsLibrary || binding.root != "${host.home.trimEnd('/')}/Library") return
        if (host.home != "/") host.checkDirectory(host.home)
        if (host.stat(binding.root) == null) {
            host.mkdir(binding.root)
            host.chmod(binding.root, 448)
        }
        host.checkDirectory(binding.root)
        require(host.list(binding.root).isEmpty())
    }

    internal fun install(host: Host, bundle: HelperBundle) {
        val entry = requireNotNull(artifact)
        prepareFolder(host)
        require(home == host.home)
        // An install cannot strand an interrupted personal publication behind the helper fence.
        if (!createsLibrary) requireClean(host, binding.root)
        val uid = Installer(host, bundle, binding.root).checkTree(true)
        val path = "$home/$GATE"
        if (!host.matches(path, entry, uid)) {
            require(action == Approval.INSTALL)
            val tmp = "$home/.local/lib/doxa-remote/.stage-${UUID.randomUUID()}"
            val bytes = bundle.bytes(entry)
            require(host.stat(tmp) == null)
            host.put(tmp, bytes.inputStream())
            host.chmod(tmp, 448)
            require(host.matches(tmp, entry, uid))
            host.publish(tmp, path)
            require(host.matches(path, entry, uid))
        }
    }
}

internal fun Host.matches(path: String, artifact: Artifact, uid: Int): Boolean {
    val file = stat(path) ?: return false
    if (file.uid != uid || !file.regular || file.mode != 448 || file.size != artifact.size.toLong() ||
        get(path).use { it.bounded(artifact.size) }.sha() != artifact.digest)
        throw SetupFailure("Cloud Librarian differs from this build. Leave the existing gate in place. Check the installed build and follow the owner handoff procedure.")
    return true
}

private fun requireClean(host: Host, root: String) {
    val revision = host.stat("$root/revision")
    if (revision == null || !revision.regular || revision.size % 2L != 0L)
        throw SetupFailure("An unfinished change needs attention. Reconnect the writing device before installing Cloud Librarian.")
}

internal fun inspectOwner(host: Host, bundle: HelperBundle, target: Binding, offerHelper: Boolean,
                          saved: ConnectionState?, allowUpdate: Boolean = false): OwnerPlan {
    val folder = target.root
    val missing = saved == null && folder == "${host.home.trimEnd('/')}/Library" && host.stat(folder) == null
    if (!missing) host.checkDirectory(folder) else if (host.home != "/") host.checkDirectory(host.home)
    val fresh = missing || host.list(folder).isEmpty()
    val header = if (fresh) null else {
        if (host.stat("$folder/library.json")?.regular != true)
            throw SetupFailure("Choose an empty folder or an existing Doxa v4 library.")
        decode(host.get("$folder/library.json").use { it.bounded(65536) }).also {
            if (it["schema"] != JsonPrimitive(4) || it["encoding"] != JsonPrimitive(1) ||
                it["layout"] != JsonPrimitive("bundle1") || (it.text("access") !in setOf("personal", "gated") &&
                    !(allowUpdate && offerHelper && it.text("access") == "fallback")))
                throw SetupFailure("Choose an empty folder or an active Doxa v4 library. Older stores and withdrawn gates cannot connect here.")
            if (it.text("access") != "personal") it.requireUserModel()
        }
    }
    val binding = header?.let { target.copy(libraryId = it.text("libraryId")) } ?: target
    val profile = header?.text("ownerProfileId") ?: UUID.randomUUID().toString()
    OwnerIdentity(binding, profile)
    if (saved != null && (fresh || saved.binding != binding || saved.profileId != profile))
        throw SetupFailure("The library or owner profile changed. Check the folder before reconnecting.")
    val gated = header?.text("access") == "gated"
    fun personal(reason: String? = null): OwnerPlan {
        if (gated || saved?.mode == Mode.RESTRICTED)
            throw SetupFailure("This library requires Cloud Librarian. Use the owner device key or scan an invitation.")
        host.requireHelperAbsent()
        if (!fresh) OwnerIdentity(binding, profile).checkStore(host)
        return OwnerPlan(binding, profile, fresh, false, host.home, null, Approval.SFTP_ONLY,
            saved?.sftpWarningAccepted != true, false, reason)
    }
    if (!offerHelper) return personal()
    val machine = try {
        host.execute("uname -m", byteArrayOf().inputStream()) { it.bounded(65) }
    } catch (_: Exception) {
        return personal("SSH commands are unavailable. Use one writing device at a time.")
    }
    val entry = bundle.artifact(Architecture.detect(machine))
    binding.checkLinkEndpoint()
    commandPath(folder)
    val home = commandPath(host.home)
    val uid = Installer(host, bundle, folder).checkTree(false)
    if (allowUpdate && header != null && (gated || header.text("access") == "fallback")) {
        val update = host.reviewUpdate(entry, uid, header, OwnerIdentity(binding, profile))
        if (update != null) {
            requireClean(host, folder)
            return OwnerPlan(binding, profile, false, true, home, entry, Approval.EXECUTE,
                warning = false, mayDeclineInstall = false, update = update)
        }
    }
    if (header?.text("access") == "fallback" && host.stat("$home/$GATE") == null)
        throw SetupFailure("Review the paused library before resuming sharing.")
    val installed = host.matches("$home/$GATE", entry, uid)
    if (gated && !installed)
        throw SetupFailure("The active gate is missing. Reinstalling cannot restore its identity. Check the original server and recover the library before connecting.")
    if (!fresh) requireClean(host, folder)
    if (!fresh && !gated && !installed) OwnerIdentity(binding, profile).checkStore(host)
    val canDecline = !installed && !gated && saved?.mode != Mode.RESTRICTED &&
        runCatching { host.requireHelperAbsent() }.isSuccess
    return OwnerPlan(binding, profile, fresh, gated, home, entry,
        if (installed) Approval.EXECUTE else Approval.INSTALL, false, canDecline)
}
