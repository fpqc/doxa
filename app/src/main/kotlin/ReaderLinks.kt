package io.github.fpqc.doxa

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.*
import io.github.fpqc.doxa.cloudlibrary.UntrustedServer
import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.cloudlibrary.v4.*
import kotlinx.coroutines.*
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Public tracking only. The one-time QR secret is never written to preferences. */
@Serializable
internal data class ReaderInvitation(
    val owner: OwnerDevice,
    val invitationId: String,
    val displayName: String,
    val role: String,
    val existing: LibraryUser?,
) {
    init {
        require(UUID.fromString(invitationId).toString() == invitationId)
        require(ReaderDraft(displayName, ReaderRole.from(role)).ready)
        if (existing != null) {
            require(existing.status == "active" && !existing.isOwner && existing.profileId != owner.profileId)
            require(existing.displayName == displayName && existing.role == role)
        }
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

internal class ReaderLinks(
    context: Context, private val sftp: LibrarySftp, private val scope: CoroutineScope,
    private val credentials: ReaderCredentials = ReaderCredentials(context),
) {
    private val prefs = context.getSharedPreferences("cloud_owner_v4", Context.MODE_PRIVATE)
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

    fun finishClaim(error: String?) {
        reload()
        if (!saved) return
        openReader()
        if (!showing || ownerPanel) return
        if (error == null) sftp.useReader() else message = error
    }

    var recovery by mutableStateOf<LibraryUser?>(null)
        private set
    var existingMode by mutableStateOf(false)
        private set
    var choices by mutableStateOf<List<LibraryUser>?>(null)
        private set
    val canIssue get() = pending == null && if (existingMode) recovery != null else draft.ready

    private fun resetRecipient(user: LibraryUser? = null) {
        recovery = user
        existingMode = user != null
        choices = null
        draft = ReaderDraft()
        message = null
    }

    fun changeRecipient() {
        if (!showing || !ownerPanel || busy || pending != null) return
        resetRecipient()
    }

    fun selectReader(user: LibraryUser) {
        if (!showing || !ownerPanel || busy || pending != null || !existingMode) return
        if (choices?.any { it === user } != true) return
        recovery = user
        message = null
    }

    fun loadReaders(activity: Activity) {
        if (!showing || !ownerPanel || busy || pending != null) return
        resetRecipient()
        existingMode = true
        val owner = try { activeOwner() } catch (e: SetupFailure) { message = e.reason; return }
        val target = owner.binding.destination()
        if (!sftp.users.canManage || sftp.vault.admin?.binding != target.adminBinding()) {
            message = "Reconnect with this library’s Owner key to load existing users."
            return
        }
        sftp.authenticate(activity, target, forReader = true) {
            if (!showing || !ownerPanel || !existingMode || pending != null) return@authenticate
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

    var pending by mutableStateOf<ReaderInvitation?>(null)
        private set
    var receipt by mutableStateOf<OwnerInvitation?>(null)
        private set
    var draft by mutableStateOf(ReaderDraft())
        private set
    val review: ReaderDraft get() = pending?.let { ReaderDraft(it.displayName, ReaderRole.from(it.role)) }
        ?: recovery?.let { ReaderDraft(it.displayName, ReaderRole.from(it.role)) }
        ?: draft

    fun editDraft(value: ReaderDraft) {
        if (showing && ownerPanel && !busy && pending == null && !existingMode) draft = value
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
    val request get() = local?.request
    val device get() = local?.device
    fun resumes(state: ConnectionState) = verified && local?.device?.matches(state) == true

    private fun slot(id: String) = "invite.reader/$id"
    // Presence means a request may still need reconciliation. Only the server can report its status.
    val hasSavedInvitation get() = sftp.enrollment.device?.let { prefs.contains(slot(it.grantId)) } == true

    private fun stored(owner: OwnerDevice) = prefs.getString(slot(owner.grantId), null)?.let {
        Json.decodeFromString<ReaderInvitation>(it).also { saved -> require(saved.owner == owner) }
    }

    fun forgetApproval(id: String) {
        prefs.edit().remove(slot(id)).apply()
        pending = null
        receipt = null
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
                if (previous != null && previous.existing?.profileId != recover.profileId)
                    throw SetupFailure("Open People → Review reader invitation to check or cancel the previous invitation before recovering this device.")
            }
            resetRecipient(previous?.existing ?: recover)
            pending = previous
            receipt = null
            ownerPanel = true
            message = null
            showing = true
        } catch (e: Exception) {
            sftp.message = (e as? SetupFailure)?.reason ?: "Cannot read the saved invitation. Check storage and reopen the invitation in People."
        }
    }

    fun openReader() {
        if (busy) return
        reload()
        if (unreadable || (attached && sftp.remote.readerRole == null) || sftp.enrollment.device != null ||
            prefs.contains("owner") || prefs.contains("creating") || sftp.vault.hasAdmin || sftp.vault.saved) {
            sftp.message = if (unreadable) "Cannot read the saved reader key. Check local storage before linking again."
                else "Finish or forget the existing connection in Cloud Library → Connection before joining as a reader."
            return
        }
        pending = null
        receipt = null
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
        pending = null
        receipt = null
        sftp.authorization.lock()
    }

    private suspend fun perform(
        failure: String, operation: InvitationAction? = null, work: suspend () -> Unit,
    ) {
        if (busy || !showing) return
        working = true
        message = null
        try {
            work()
        } catch (e: CancellationException) {
            throw e
        } catch (_: UntrustedServer) {
            message = "The SSH server key changed. Ask the library owner to check the server before reconnecting."
        } catch (e: SetupFailure) {
            message = operation?.feedback(e.reason) ?: when {
                e.reason == "UNSUPPORTED_SCHEMA" ->
                    "This library or helper uses an incompatible access model. Check the version with the library owner."
                e.reason.matches(Regex("[A-Z_]+")) -> failure
                else -> e.reason
            }
        } catch (_: Exception) {
            message = failure
        } finally {
            // A composition may disappear after the preference commit but before
            // the IO dispatcher returns. Resume the durable request, never a new key.
            if (!ownerPanel) reload()
            working = false
        }
    }

    private fun authorize(
        activity: Activity, expected: ReaderInvitation?, operation: InvitationAction,
        action: suspend (OwnerDevice, SftpDestination) -> Unit,
    ) {
        if (!ownerPanel || !showing || busy || pending != expected) return
        val owner = try { activeOwner() } catch (e: SetupFailure) { message = e.reason; return }
        val target = owner.binding.destination()
        if (!sftp.users.canManage || sftp.vault.admin?.binding != target.adminBinding()) {
            message = "Reconnect with this library’s Owner key to manage invitations."
            return
        }
        sftp.authenticate(activity, target, forReader = true) {
            if (ownerPanel && showing && pending == expected) scope.launch(start = CoroutineStart.UNDISPATCHED) {
                perform("Couldn’t confirm the invitation. Check your connection and refresh the invitation status.", operation) {
                    // An interrupted refresh or cancellation must not leave an old ISSUED receipt on screen.
                    receipt = null
                    try {
                        check(stored(owner) == expected)
                        action(owner, target)
                    } finally {
                        // A lost reply may leave an active code. Resume by ID, never replay the grant.
                        pending = stored(owner)
                    }
                }
            }
        }
    }

    fun issue(activity: Activity, reviewed: ReaderDraft, display: InvitationDisplay) {
        val selected = recovery
        if (!canIssue || reviewed != review) return
        authorize(activity, null, InvitationAction.INVITE_READER) { owner, target ->
            if (!canIssue || reviewed != review || selected != recovery) return@authorize
            val invitation = ReaderInvitation(owner, UUID.randomUUID().toString(), reviewed.displayName,
                reviewed.role.wire, selected)
            display.show { draw ->
                val issued = withOwner(owner, target) { admin, status, guard ->
                    if (!status.gated || status.revision % 2 != 0L ||
                        status.profileId != owner.profileId || status.rootId != owner.rootId)
                        throw SetupFailure("Finish the pending library change, then open People → Invite.")
                    if (selected != null && selected !in admin.users(status))
                        throw SetupFailure("Access changed. Refresh users and choose the person again.")
                    guard()
                    check(stored(owner) == null)
                    check(prefs.edit().putString(slot(owner.grantId), Json.encodeToString(invitation)).commit())
                    guard()
                    admin.inviteReader(status, invitation.invitationId, invitation.displayName, invitation.role,
                        selected, approved = true, draw = draw)
                }
                check(issued.invitationId == invitation.invitationId && issued.singleScan)
                receipt = issued
                issued
            }
        }
    }

    fun checkInvitation(activity: Activity, expected: ReaderInvitation, cancel: Boolean) {
        val operation = if (cancel) InvitationAction.CANCEL else InvitationAction.REFRESH
        authorize(activity, expected, operation) { owner, target ->
            val result = withOwner(owner, target) { admin, status, guard ->
                guard()
                if (cancel) admin.cancelReaderInvitation(status, expected.invitationId)
                else admin.readerInvitation(status, expected.invitationId)
            }
            check(result.invitationId == expected.invitationId && stored(owner) == expected)
            if (result.state != LinkState.ISSUED && result.state != LinkState.PENDING) {
                check(prefs.edit().remove(slot(owner.grantId)).commit())
                resetRecipient()
            }
            receipt = result
        }
    }

    suspend fun forgetInvitation(expected: ReaderInvitation) {
        if (!ownerPanel || pending != expected) return
        perform("Cannot forget the invitation. Check storage and open People → Invite.") {
            val owner = activeOwner()
            check(stored(owner) == expected)
            check(prefs.edit().remove(slot(owner.grantId)).commit())
            pending = null
            receipt = null
            resetRecipient()
        }
    }

    suspend fun connect() {
        if (busy || !showing || ownerPanel) return
        sftp.useReader()
    }

    suspend fun login(interactive: Boolean): ReaderRole? {
        val before = local ?: throw SetupFailure("This phone has no saved reader key. Request a new reader link.")
        if (!interactive && !verified) throw SetupFailure("Open Reader access to finish connecting this device.")
        val prior = sftp.remote.state
        val access = withContext(Dispatchers.IO) { credentials.enrollment(before) }
        // A previous attempt may have saved the new revision before attaching it.
        // Even then, openProvider must authenticate the grant against the live library.
        val accepted = try {
            sftp.client.connectReader(access)
            before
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
            val refreshed = withContext(Dispatchers.IO) { credentials.refreshAccess(before, live) }
            local = refreshed
            issuer.reload()
            if (!before.verified || prior == null)
                throw SetupFailure("This invitation now grants " + ReaderRole.from(live.role).title +
                    " access. Review Reader access, then connect.")
            // Retry the login once. attach() archives the old ledger and starts an empty queue.
            val retry = withContext(Dispatchers.IO) { credentials.enrollment(refreshed) }
            try {
                sftp.client.connectReader(retry)
            } catch (_: UserAccessChanged) {
                throw SetupFailure("Your permissions changed again during sign-in. Refresh the library to reconnect.")
            }
            refreshed
        }
        try {
            local = withContext(Dispatchers.IO) { credentials.markVerified(accepted) }
            issuer.reload()
        } catch (e: Exception) {
            sftp.remote.disconnect()
            throw e
        }
        dismiss()
        val device = requireNotNull(accepted.device)
        return if (prior != null && prior.accessRevision != device.accessRevision) ReaderRole.from(device.role) else null
    }

    suspend fun clear() = perform("Couldn’t clear the reader key. Check storage and retry.") {
        check(!ownerPanel && !attached)
        forgetLocal()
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
