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
            plan.expected.rootId, plan.grantId, plan.role, plan.request.publicData, plan.existing?.accessRevision ?: 1L))
    }

    fun belongsTo(owner: OwnerDevice) = plan.expected.run {
        binding == owner.binding && profileId == owner.profileId && rootId == owner.rootId
    }
}

/** Local form only. Scanning a phone never supplies the person's name or permissions. */
internal data class ReaderDraft(val name: String = "", val role: ReaderRole = ReaderRole.GUEST) {
    val displayName get() = name.trim()
    val invalid get() = displayName.any(Char::isISOControl) || displayName.encodeToByteArray().size > 64
    val ready get() = displayName.isNotBlank() && !invalid
}

internal fun eligibleReaders(users: List<LibraryUser>, ownerId: String) =
    users.filter { it.status == "active" && !it.isOwner && it.profileId != ownerId }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { user: LibraryUser -> user.displayName }.thenBy { it.profileId })

internal class ReaderLinks(context: Context, private val sftp: LibrarySftp, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("cloud_owner_v4", Context.MODE_PRIVATE)
    private val credentials = ReaderCredentials(context)
    val issuer = CloudEnrollment(ReaderInvitationKeys(context, credentials))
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

    val canLink get() = sftp.remote.state?.let { state ->
        resumes(state) && state.readerRole in setOf("friend", "manager") &&
            state.accessRevision == local?.device?.accessRevision
    } == true

    fun openLinks() {
        if (busy || !canLink) return
        issuer.reload()
        if (issuer.device == null) {
            sftp.message = "Reconnect to verify your permission before linking a device."
            return
        }
        showing = false
        sftp.linking = true
    }

    // A linked reader must live only in the reader slot, even when assigned Manager.
    fun claim(ticket: OwnerJoin, label: String): OwnerDevice {
        if (ticket.ownerProfile || saved || attached || prefs.contains("owner") || prefs.contains("creating") ||
            sftp.vault.hasAdmin || sftp.vault.saved)
            throw SetupFailure("Finish or forget the existing connection before linking another reading profile.")
        return requireNotNull(credentials.create(label, ticket).device).linkIdentity()
    }

    fun finishClaim() {
        reload()
        if (saved) openReader()
    }

    var recovery by mutableStateOf<LibraryUser?>(null)
        private set
    var existingMode by mutableStateOf(false)
        private set
    var choices by mutableStateOf<List<LibraryUser>?>(null)
        private set
    val canScan get() = if (existingMode) recovery != null else draft.ready

    private fun resetRecipient(user: LibraryUser? = null) {
        recovery = user
        existingMode = user != null
        choices = null
        scanned = null
        draft = ReaderDraft()
        message = null
    }

    fun changeRecipient() {
        if (!showing || !ownerPanel || busy || assignment != null) return
        resetRecipient()
    }

    fun selectReader(user: LibraryUser) {
        if (!showing || !ownerPanel || busy || assignment != null || scanned != null || !existingMode) return
        if (choices?.any { it === user } != true) return
        recovery = user
        message = null
    }

    fun loadReaders(activity: Activity) {
        if (!showing || !ownerPanel || busy || assignment != null || scanned != null) return
        resetRecipient()
        existingMode = true
        val owner = try { activeOwner() } catch (e: SetupFailure) { message = e.reason; return }
        val target = owner.binding.destination()
        if (!sftp.users.canManage || sftp.vault.admin?.binding != target.adminBinding()) {
            message = "Reconnect with this library’s Owner key to load existing users."
            return
        }
        sftp.authenticate(activity, target, forReader = true) {
            if (!showing || !ownerPanel || !existingMode || assignment != null || scanned != null) return@authenticate
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                perform("Couldn’t load users. Check the connection and refresh the list.") {
                    val users = withOwner(owner, target) { admin, status, guard ->
                        val rows = admin.users(status)
                        guard()
                        eligibleReaders(rows, owner.profileId)
                    }
                    check(owner == activeOwner() && sftp.users.canManage)
                    choices = users
                }
            }
        }
    }

    private suspend fun <T> withOwner(
        owner: OwnerDevice, target: SftpDestination,
        action: (OwnerBootstrap, OwnerStatus, () -> Unit) -> T,
    ): T {
        val guard = sftp.authorization.guard(target)
        check(owner == activeOwner() && sftp.users.canManage)
        val login = sftp.vault.fullLogin(target.adminBinding(), guard)
        return withContext(Dispatchers.IO) {
            guard()
            login.prepareRemote(HelperBundle { error("No installation during enrollment") },
                TransferQueue(), libraryId = owner.binding.libraryId, requireCredential = true).use { setup ->
                setup.ownerAdmin(owner.binding, fullAccessApproved = true).use { admin ->
                    val status = admin.inspect()
                    owner.requireLiveAdministrator(status, admin.roster(status))
                    guard()
                    action(admin, status, guard)
                }
            }
        }
    }

    private var approval by mutableStateOf<ReaderApproval?>(null)
    private var scanned by mutableStateOf<ReaderRequest?>(null)
    var draft by mutableStateOf(ReaderDraft())
        private set
    val review: ReaderDraft get() = assignment?.let { ReaderDraft(it.displayName, ReaderRole.from(it.role)) }
        ?: recovery?.let { ReaderDraft(it.displayName, ReaderRole.from(it.role)) }
        ?: draft
    val hasHeldRequest get() = sftp.enrollment.device?.let { owner ->
        prefs.all.keys.any { it.startsWith(slot(owner.grantId) + "/") }
    } == true

    fun editDraft(value: ReaderDraft) {
        if (showing && ownerPanel && !busy && assignment == null && !existingMode) draft = value
    }

    var ownerPanel by mutableStateOf(false)
        private set
    var showing by mutableStateOf(false)
        private set
    private var working by mutableStateOf(false)
    val busy get() = working || issuer.busy || sftp.busy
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

    fun openOwner(recover: LibraryUser? = null) {
        if (busy) return
        try {
            val owner = activeOwner()
            val previous = stored(owner)
            if (recover != null) {
                require(!recover.isOwner && recover.status == "active" && recover.profileId != owner.profileId)
                if (previous != null && previous.plan.existing?.profileId != recover.profileId)
                    throw SetupFailure("Open Enroll new device → For someone else to finish or set aside the previous approval before recovering this device.")
            }
            resetRecipient(previous?.plan?.existing ?: recover)
            approval = previous
            scanned = previous?.plan?.request
            ownerPanel = true
            message = null
            showing = true
        } catch (e: Exception) {
            sftp.message = (e as? SetupFailure)?.reason ?: "Cannot read the saved approval. Check storage and reopen Enroll new device → For someone else."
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
        resetRecipient()
        ownerPanel = false
        message = null
        showing = true
        sftp.linking = true
    }

    fun dismiss() {
        if (working) return
        showing = false
        resetRecipient()
        sftp.linking = false
        ownerPanel = false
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
            message = if (e.reason == "UNSUPPORTED_SCHEMA")
                "This library or helper uses an incompatible access model. Check the version with the library owner."
            else if (e.reason.matches(Regex("[A-Z_]+"))) "$failure (${e.reason})" else e.reason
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

    fun scanRequest(frame: ByteArray) = scanRequest(frame, resumeOnly = false)

    fun scanRequest(frame: ByteArray, resumeOnly: Boolean) {
        try {
            if (!showing || !ownerPanel || busy || assignment != null) return
            if (existingMode && recovery == null) throw SetupFailure("Choose an existing user before scanning a request.")
            scanned = null
            val request = ReaderRequest.parse(frame)
            val owner = activeOwner()
            val saved = stored(owner, held(owner, request))
            if (saved != null) {
                if (request != saved.plan.request)
                    throw SetupFailure("The name for this key has changed. Check the original request on the new phone.")
                if (recovery?.profileId != saved.plan.existing?.profileId)
                    throw SetupFailure("This request was set aside for a different user. Return to the original approval or scan a fresh request.")
                recovery = saved.plan.existing
                save(owner, saved)
            } else if (resumeOnly) {
                throw SetupFailure("No saved approval matches this phone. Scan the original request or enter a name to add a new reader.")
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

    fun assign(activity: Activity, candidate: ReaderRequest, confirmed: ReaderDraft, compared: Boolean) {
        val restore = recovery
        if (!showing || !ownerPanel || !compared || busy || device != null) return
        if (existingMode != (restore != null) || candidate != scanned || confirmed != review || !confirmed.ready) return
        val role = confirmed.role.wire
        val displayName = assignment?.displayName ?: restore?.displayName ?: confirmed.displayName
        val owner = try { activeOwner() } catch (e: SetupFailure) { message = e.reason; return }
        val target = with(owner.binding) { SftpDestination(host, port, account, root, fingerprint) }
        if (!sftp.users.canManage || sftp.vault.admin?.binding != target.adminBinding()) {
            message = "Use Enroll new device → For someone else on the owner phone that has the Owner key for this library."
            return
        }
        sftp.authenticate(activity, target, forReader = true) {
            if (ownerPanel && showing && candidate == scanned && restore == recovery && confirmed == review) scope.launch(start = CoroutineStart.UNDISPATCHED) {
                perform("Couldn’t confirm access. Check the connection and QR permissions, then retry the same request.") {
                    withOwner(owner, target) { admin, status, guard ->
                        val review = stored(owner) ?: run {
                            if (!status.gated || status.revision % 2 != 0L ||
                                status.profileId != owner.profileId || status.rootId != owner.rootId)
                                throw SetupFailure("Finish the pending library change, then reopen Enroll new device → For someone else.")
                            val plan = if (restore == null) ReaderAssignment.create(status, candidate, role, displayName)
                            else {
                                if (restore !in admin.users(status))
                                    throw SetupFailure("Access changed. Choose Change user and refresh the list before approving this phone.")
                                ReaderAssignment.recovery(status, candidate, restore)
                            }
                            ReaderApproval(plan).also { save(owner, it) }
                        }
                        require(review.plan.request == candidate && review.plan.role == role && review.plan.displayName == displayName)
                        guard()
                        check(review.plan.existing == restore)
                        val granted = if (restore == null) admin.assignReader(review.plan, candidate.fingerprint, confirmed = true)
                            else admin.recoverReader(review.plan, candidate.fingerprint, confirmed = true)
                        save(owner, review.copy(result = granted))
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
        val prior = sftp.remote.state
        val access = withContext(Dispatchers.IO) { credentials.enrollment(before) }
        val changing = prior != null && prior.accessRevision != access.device.accessRevision
        try {
            // openProvider verifies live authority. A second login is only needed to
            // recover the new identity after a changed permission fences publication.
            if (changing && !interactive) throw UserAccessChanged()
            sftp.client.connectReader(access)
        } catch (error: SetupFailure) {
            if (error.reason == "UNSUPPORTED_SCHEMA")
                throw SetupFailure("This helper or library uses an incompatible access model. Ask the owner to verify the installed version.")
            throw error
        } catch (_: UserAccessChanged) {
            sftp.remote.provider?.let { sftp.lostConnection(it, LibraryAction.OTHER) }
            val live = withContext(Dispatchers.IO) { access.verify() }
            if (prior != null && !live.matches(prior))
                throw SetupFailure("Verify the original reader profile and device before reconnecting.")
            if (prior != null && live.accessRevision <= (prior.accessRevision ?: Long.MAX_VALUE))
                throw SetupFailure("The server returned older permissions. Check the library with the owner.")
            local = withContext(Dispatchers.IO) { credentials.refreshAccess(before, live) }
            issuer.reload()
            // Capture fresh approval even if a later promotion restored the former role.
            throw SetupFailure("Your access changed to " + ReaderRole.from(live.role).title +
                ". Previous transfers and edits are paused. Review Reader access, then connect to start new transfers.")
        }
        try {
            local = withContext(Dispatchers.IO) { credentials.markVerified(before) }
            issuer.reload()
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
        resetRecipient()
    }

    suspend fun clear() = perform("Couldn’t clear the saved link. Check storage and retry.") {
        if (ownerPanel) {
            check(approval?.result != null)
            val owner = activeOwner()
            check(prefs.edit().remove(slot(owner.grantId)).commit())
            approval = null
            scanned = null
            draft = ReaderDraft()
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
        issuer.reload()
    }
}
