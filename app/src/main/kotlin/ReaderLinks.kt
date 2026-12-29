package io.github.fpqc.doxa

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.*
import io.github.fpqc.doxa.cloudlibrary.UntrustedServer
import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.cloudlibrary.v4.*
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Save the public assignment before sending it, then retain the matching response for rescans. */
@Serializable
internal data class ReaderApproval(val plan: ReaderAssignment, val result: ReaderDevice? = null) {
    init {
        if (result != null) require(result == ReaderDevice(plan.expected.binding, plan.profileId,
            plan.expected.rootId, plan.grantId, plan.role, plan.request.publicData))
    }

    fun belongsTo(owner: OwnerDevice) = plan.expected.run {
        binding == owner.binding && profileId == owner.profileId && rootId == owner.rootId
    }
}

internal class ReaderLinks(context: Context, private val sftp: LibrarySftp, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("cloud_owner_v4", Context.MODE_PRIVATE)
    private val credentials = ReaderCredentials(context)
    private var unreadable by mutableStateOf(false)
    private var local by mutableStateOf<ReaderRecord?>(null)
    init { reload() }

    private fun reload() {
        local = try {
            credentials.read().also { unreadable = false }
        } catch (_: Exception) {
            unreadable = true
            null
        }
    }

    private var approval by mutableStateOf<ReaderApproval?>(null)
    private var scanned by mutableStateOf<ReaderRequest?>(null)
    var ownerPanel by mutableStateOf(false)
        private set
    var showing by mutableStateOf(false)
        private set
    private var working by mutableStateOf(false)
    val busy get() = working || sftp.busy
    var message by mutableStateOf<String?>(null)
        private set
    val saved get() = local != null || unreadable
    val attached get() = sftp.remote.state != null
    val verified get() = local?.verified == true
    val request get() = if (ownerPanel) scanned else local?.request
    val assignment get() = approval?.plan
    val device get() = if (ownerPanel) approval?.result else local?.device
    fun resumes(state: ConnectionState) = verified && local?.device?.matches(state) == true

    private fun slot(id: String) = "review.reader/$id"
    private fun held(owner: OwnerDevice, request: ReaderRequest) = slot(owner.grantId) + "/" + request.fingerprint
    private fun stored(owner: OwnerDevice, key: String = slot(owner.grantId)) = prefs.getString(key, null)?.let {
        Json.decodeFromString<ReaderApproval>(it).also { review -> require(review.belongsTo(owner)) }
    }
    private fun save(owner: OwnerDevice, value: ReaderApproval) {
        require(value.belongsTo(owner))
        check(prefs.edit().putString(slot(owner.grantId), Json.encodeToString(value))
            .remove(held(owner, value.plan.request)).commit())
        approval = value
    }
    fun forgetApproval(id: String) {
        val edit = prefs.edit().remove(slot(id))
        prefs.all.keys.filter { it.startsWith(slot(id) + "/") }.forEach { edit.remove(it) }
        edit.apply()
        approval = null
    }

    private fun activeOwner(): OwnerDevice {
        val link = sftp.enrollment
        val owner = link.device
        val state = sftp.remote.state
        if (owner == null || !link.verified || link.invitationId != null || state?.mode != Mode.RESTRICTED ||
            state.readerRole != null || owner.binding != state.binding || owner.rootId != state.rootId ||
            owner.profileId != state.profileId || saved)
            throw SetupFailure("Connect this owner device and finish any open invitation before adding a reader.")
        return owner
    }

    fun openOwner() {
        if (busy) return
        try {
            val owner = activeOwner()
            approval = stored(owner)
            scanned = approval?.plan?.request
            ownerPanel = true
            message = null
            showing = true
        } catch (e: Exception) {
            sftp.message = (e as? SetupFailure)?.reason ?: "Cannot read the saved approval. Check storage and reopen Add a reader."
        }
    }

    fun openReader() {
        if (busy) return
        reload()
        if (unreadable || (attached && sftp.remote.readerRole == null) || sftp.enrollment.device != null ||
            prefs.contains("owner") || prefs.contains("creating") || sftp.vault.hasAdmin || sftp.vault.saved) {
            sftp.message = if (unreadable) "Cannot read the saved reader key. Check local storage before linking again."
                else "Finish or forget the existing connection in Manage access before joining as a reader."
            return
        }
        approval = null
        ownerPanel = false
        message = null
        showing = true
        sftp.linking = true
    }

    fun dismiss() {
        if (working) return
        showing = false
        sftp.linking = false
        ownerPanel = false
        scanned = null
        approval = null
        sftp.authorization.lock()
    }

    private suspend fun perform(failure: String, work: suspend () -> Unit) {
        if (busy || !showing) return
        working = true
        message = null
        try {
            work()
        } catch (e: CancellationException) {
            throw e
        } catch (_: UntrustedServer) {
            message = "Server key changed. Check the server fingerprint with the library owner before retrying."
        } catch (e: SetupFailure) {
            message = if (e.reason.matches(Regex("[A-Z_]+"))) "$failure (${e.reason})" else e.reason
        } catch (_: Exception) {
            message = failure
        } finally {
            // A composition may disappear after the preference commit but before
            // the IO dispatcher returns. Resume the durable request, never a new key.
            if (!ownerPanel) reload()
            working = false
        }
    }

    suspend fun create(label: String) = perform("Cannot create a reader key. Check Android Keystore and storage, then retry.") {
        check(!ownerPanel && !attached && !saved)
        local = withContext(Dispatchers.IO) { credentials.create(label) }
    }

    fun scanRequest(frame: ByteArray) {
        try {
            if (!showing || !ownerPanel || busy || assignment != null) return
            scanned = null
            val request = ReaderRequest.parse(frame)
            val owner = activeOwner()
            stored(owner, held(owner, request))?.let { saved ->
                if (request != saved.plan.request)
                    throw SetupFailure("The name for this key has changed. Check the original request on the new phone.")
                save(owner, saved)
            }
            scanned = request
            message = null
        } catch (e: Exception) {
            message = (e as? SetupFailure)?.reason ?: "Cannot restore this request. Check storage and scan the original code again."
        } finally { frame.fill(0) }
    }

    fun scanApproval(frame: ByteArray) {
        val before = local
        if (ownerPanel || !showing || busy || before == null || before.device != null) {
            frame.fill(0)
            return
        }
        val response = try {
            ReaderDevice.parse(frame, before.request)
        } catch (e: SetupFailure) {
            message = e.reason
            return
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            perform("Cannot save the approval. Check available storage and scan the same approval again.") {
                local = withContext(Dispatchers.IO) { credentials.accept(before, response) }
            }
        }
    }

    fun assign(activity: Activity, role: String, compared: Boolean) {
        val candidate = scanned ?: return
        if (!showing || !ownerPanel || !compared || busy || device != null) return
        val owner = try { activeOwner() } catch (e: SetupFailure) { message = e.reason; return }
        val target = with(owner.binding) { SftpDestination(host, port, account, root, fingerprint) }
        if (sftp.vault.admin?.binding != target.adminBinding()) {
            message = "Use Add a reader on the owner phone that has the Full-access key for this library."
            return
        }
        sftp.authenticate(activity, target, forReader = true) {
            if (ownerPanel && showing && candidate == scanned) scope.launch(start = CoroutineStart.UNDISPATCHED) {
                perform("Couldn’t confirm access. Check the connection and QR permissions, then retry the same request.") {
                    val guard = sftp.authorization.guard(target)
                    check(owner == activeOwner())
                    val login = sftp.vault.fullLogin(target.adminBinding(), guard)
                    withContext(Dispatchers.IO) {
                        guard()
                        login.prepareRemote(HelperBundle { error("No installation during enrollment") },
                            TransferQueue(), libraryId = owner.binding.libraryId).use { setup ->
                            setup.ownerAdmin(owner.binding, fullAccessApproved = true).use { admin ->
                                val review = stored(owner) ?: run {
                                    val status = admin.inspect()
                                    if (!status.gated || status.revision % 2 != 0L)
                                        throw SetupFailure("Finish the pending library change, then reopen Add a reader.")
                                    ReaderApproval(ReaderAssignment.create(status, candidate, role)).also { save(owner, it) }
                                }
                                require(review.plan.request == candidate && review.plan.role == role)
                                guard()
                                val granted = admin.assignReader(review.plan, candidate.fingerprint, confirmed = true)
                                save(owner, review.copy(result = granted))
                            }
                        }
                    }
                }
            }
        }
    }

    suspend fun connect() {
        if (busy || !showing || ownerPanel) return
        sftp.useReader()
    }

    suspend fun login(interactive: Boolean) {
        val before = local ?: throw SetupFailure("This phone has no saved reader key. Request a new reader link.")
        if (!interactive && !verified) throw SetupFailure("Open Reader access to verify the approval before connecting.")
        val access = withContext(Dispatchers.IO) { credentials.enrollment(before) }
        sftp.remote.connectReader(access)
        try {
            local = withContext(Dispatchers.IO) { credentials.markVerified(before) }
        } catch (e: Exception) {
            sftp.remote.disconnect()
            throw e
        }
        dismiss()
    }

    suspend fun setAside() = perform("Cannot save the pending request. Check available storage and try again.") {
        val owner = activeOwner()
        val review = requireNotNull(approval)
        check(review.result == null)
        withContext(Dispatchers.IO) {
            check(stored(owner) == review)
            check(prefs.edit().remove(slot(owner.grantId))
                .putString(held(owner, review.plan.request), Json.encodeToString(review)).commit())
        }
        approval = null
        scanned = null
    }

    suspend fun clear() = perform("Couldn’t clear the saved link. Check storage and retry.") {
        if (ownerPanel) {
            check(approval?.result != null)
            val owner = activeOwner()
            check(prefs.edit().remove(slot(owner.grantId)).commit())
            approval = null
            scanned = null
        } else {
            check(!attached)
            forgetLocal()
        }
    }

    suspend fun forgetLocal() {
        withContext(Dispatchers.IO) {
            check(credentials.read() == local)
            credentials.forget()
        }
        local = null
    }
}
