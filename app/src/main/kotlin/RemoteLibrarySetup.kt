package io.github.fpqc.doxa

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import io.github.fpqc.doxa.cloudlibrary.SftpLibrary
import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.coroutines.*
import io.github.fpqc.doxa.cloudlibrary.v4.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/** Preferences hold only non-secret bindings and queue identities. CloudVault is separate. */
internal class RemoteLibrarySetup(context: Context, scope: CoroutineScope, connected: ProfileProvider? = null) {
    private val prefs = context.getSharedPreferences("cloud_library_v4", Context.MODE_PRIVATE)
    val bundle = HelperBundle { context.assets.open("doxa-remote/$it") }
    private data class SavedSetup(val state: ConnectionState?, val queue: List<Pending>, val usedKey: Boolean)

    // A library UUID cannot identify a reader. profileKey includes the role, grant,
    // profile, root and pinned endpoint. Bind even an empty queue to that identity.
    @Serializable
    private data class ReaderQueue(val state: ConnectionState, val transfers: List<Pending>) {
        init {
            require(state.mode == Mode.RESTRICTED && state.readerRole in setOf("guest", "friend", "manager"))
            require(state.activeDigest == null && !state.sftpWarningAccepted && state.installed.isEmpty())
            validateOwnerEndpoint(state.binding, requireNotNull(state.profileId), requireNotNull(state.rootId))
            require(requireNotNull(state.profileKey).matches(Regex("[a-f0-9]{64}")))
            require((state.accessRevision ?: 0L) > 0 && state.grantId != null && state.grantFingerprint != null)
            if (transfers.any { it.libraryId != state.binding.libraryId || it.profileKey != state.profileKey ||
                    (it.work != Work.DOWNLOAD && (it.work != Work.UPLOAD || state.readerRole != "manager")) })
                throw SetupFailure(cloudText(R.string.cl_setup_transfer_original))
        }
    }

    // The profile and transfer log are one recovery unit. Never attach a
    // partially decoded queue to another library or write an empty replacement.
    private fun restore(connected: ProfileProvider?): SavedSetup {
        val saved = prefs.getString("binding", null)?.let { Json.decodeFromString<ConnectionState>(it) }
        val profile = connected?.state ?: saved
        val pending = if (profile?.readerRole != null) {
            require(saved == profile && !prefs.contains("queue"))
            val ledger = Json.decodeFromString<ReaderQueue>(requireNotNull(prefs.getString("readerQueue", null)))
            require(ledger.state == profile)
            ledger.transfers
        } else {
            require(saved?.readerRole == null && !prefs.contains("readerQueue"))
            Json.decodeFromString<List<Pending>>(prefs.getString("queue", null) ?: "[]")
        }
        require(profile != null || !prefs.contains("sshAlias"))
        // PrimaryLibrary.drain handles only file transfers. Never replay another
        // work kind through its download branch after an upgrade or partial restore.
        require(pending.all {
            it.libraryId == profile?.binding?.libraryId && (it.work == Work.UPLOAD || it.work == Work.DOWNLOAD)
        })
        require(pending.map { it.operationId }.toSet().size == pending.size)
        return SavedSetup(profile, pending, prefs.getBoolean("usedKey", false))
    }

    val restoreError: String?
    val usedKey: Boolean
    @Volatile var queue: TransferQueue
        private set

    private fun transferQueue(initial: List<Pending>): TransferQueue {
        lateinit var source: TransferQueue
        source = TransferQueue(initial) { pending ->
            requireReady()
            check(source === queue) { "This transfer belongs to an earlier permission." }
            val active = state
            if (active?.readerRole != null) save("readerQueue", Json.encodeToString(ReaderQueue(active, pending)))
            else save("queue", Json.encodeToString(pending))
        }
        return source
    }
    private fun requireReady() {
        restoreError?.let { throw SetupFailure(it) }
    }
    private fun requireOwnerSetup() {
        requireReady()
        if (readerRole != null)
            throw SetupFailure(cloudText(R.string.cl_setup_reading_exists))
    }
    private fun save(key: String, value: String?) {
        requireReady()
        check(prefs.edit().putString(key, value).commit())
    }
    var state by mutableStateOf<ConnectionState?>(null)
        private set
    val readerRole get() = state?.readerRole
    var proposal by mutableStateOf<OwnerPlan?>(null)
        private set
    private var session: RemoteSetup? = null
    var provider by mutableStateOf<ProfileProvider?>(null)
        private set

    init {
        val saved = try {
            restore(connected)
        } catch (_: Exception) {
            // Decoder messages may contain private profile or book details.
            null
        }
        restoreError = if (saved == null)
            cloudText(R.string.cl_setup_restore_failed)
        else null
        state = saved?.state
        usedKey = saved?.usedKey ?: false
        queue = transferQueue(saved?.queue.orEmpty())
        if (saved != null) provider = connected
        scope.coroutineContext[Job]?.invokeOnCompletion {
            session?.close()
            provider?.close()
        }
    }

    fun cancelProposal() {
        proposal = null
        session?.close()
        session = null
    }

    suspend fun prepare(client: SftpLibrary, offerHelper: Boolean, requireCredential: Boolean = false) {
        requireOwnerSetup()
        cancelProposal()
        withContext(Dispatchers.IO) {
            val setup = client.prepareRemote(bundle, queue, libraryId = state?.binding?.libraryId ?: UUID.randomUUID().toString(),
                requireCredential = requireCredential)
            try {
                val next = setup.planOwner(offerHelper, state, allowUpdate = requireCredential && offerHelper)
                session = setup
                proposal = next
            } catch (e: Throwable) {
                setup.close()
                throw e
            }
        }
    }

    suspend fun updateHelper(expected: OwnerPlan, authorize: () -> Unit) = withContext(Dispatchers.IO) {
        requireOwnerSetup()
        check(expected === proposal && expected.updatingHelper)
        val setup = checkNotNull(session)
        setup.updateHelper(expected, exclusive = true, authorize)
        authorize()
        proposal = setup.planOwner(true, state)
    }

    suspend fun declineInstall(expected: OwnerPlan) = withContext(Dispatchers.IO) {
        requireOwnerSetup()
        check(expected === proposal && expected.mayDeclineInstall)
        proposal = checkNotNull(session).planOwner(false, state)
    }

    var ownerHome by mutableStateOf(prefs.getString("ownerHome", null))
        private set

    private fun attach(next: ProfileProvider, setupOnly: Boolean = false,
                       upgrade: ((ConnectionState) -> Unit)? = null, reader: ReaderDevice? = null,
                       prior: ConnectionState? = null, readerQueue: TransferQueue? = null,
                       handoff: HandoffReview? = null) {
        var close = true
        try {
            val updated = next.state
            require(updated.profileKey != null && updated.profileId != null)
            // TransferQueue uses this same monitor for all saves. An enqueue must
            // see either the old connection and queue or the complete new pair.
            val last = synchronized(queue) {
                val old = state
                if (reader != null) {
                    val changing = old != null && old != updated
                    if (reader.matches(updated) && (updated.readerRole != reader.role ||
                            updated.accessRevision != reader.accessRevision)) throw UserAccessChanged()
                    if (prior != old || !reader.matches(updated) ||
                        changing && (!reader.matches(requireNotNull(old)) ||
                            reader.accessRevision <= (old.accessRevision ?: Long.MAX_VALUE)) ||
                        changing != (readerQueue != null))
                        throw SetupFailure(cloudText(R.string.cl_setup_approval_mismatch))
                    val pending = queue.snapshot()
                    if (old == null && pending.isNotEmpty())
                        throw SetupFailure(cloudText(R.string.cl_setup_transfer_reader))
                    // Keep the old grant ledger, including uncertain operations, separate from all
                    // fresh requests. A later promotion never re-authorizes a fenced publication.
                    val edit = prefs.edit()
                    if (readerQueue != null && pending.isNotEmpty()) {
                        val priorState = requireNotNull(old)
                        edit.putString("pausedReader/" + priorState.profileKey,
                            Json.encodeToString(ReaderQueue(priorState, pending)))
                    }
                    val ledger = ReaderQueue(updated, readerQueue?.snapshot() ?: pending)
                    check(edit.putString("binding", Json.encodeToString(updated))
                        .putString("readerQueue", Json.encodeToString(ledger)).remove("queue").commit())
                } else {
                    requireOwnerSetup()
                    require(updated.readerRole == null)
                    if (old != null && old != updated) {
                        if (!old.canSwitchOwnerTransport(updated, handoff) || queue.snapshot().isNotEmpty())
                            throw SetupFailure(cloudText(R.string.cl_setup_different_profile))
                        requireNotNull(upgrade).invoke(updated)
                    }
                    save("binding", Json.encodeToString(updated))
                }
                val previous = provider
                state = updated
                if (readerQueue != null) queue = readerQueue
                provider = if (setupOnly) null else next
                close = setupOnly
                previous
            }
            last?.close()
        } finally {
            if (close) next.close()
        }
    }

    suspend fun connectReader(login: ReaderEnrollment) = withContext(Dispatchers.IO) {
        requireReady()
        val prior = state
        if (prior != null && !login.device.matches(prior))
            throw SetupFailure(cloudText(R.string.cl_setup_different_reading))
        if (prior == null && queue.snapshot().isNotEmpty())
            throw SetupFailure(cloudText(R.string.cl_setup_transfer_reader))
        cancelProposal()
        val fresh = if (prior != null && login.device.accessRevision != prior.accessRevision)
            transferQueue(emptyList()) else null
        attach(login.openProvider(fresh ?: queue), reader = login.device, prior = prior, readerQueue = fresh)
    }

    suspend fun connectOwner(owner: OwnerEnrollment, upgrade: (ConnectionState) -> Unit) = withContext(Dispatchers.IO) {
        requireOwnerSetup()
        val device = owner.device
        state?.let { prior ->
            if (prior.binding != device.binding || prior.profileId != device.profileId ||
                (prior.mode == Mode.RESTRICTED && prior.rootId != device.rootId))
                throw SetupFailure(cloudText(R.string.cl_setup_check_identity))
        }
        attach(owner.openProvider(queue), upgrade = upgrade)
    }

    suspend fun approvePersonal(expected: OwnerPlan, acknowledged: Boolean, setupOnly: Boolean,
                                recovery: Map<String, JsonObject>) = withContext(Dispatchers.IO) {
        requireOwnerSetup()
        check(expected === proposal && expected.artifact == null)
        attach(checkNotNull(session).openPersonal(expected, acknowledged || !expected.warning, recovery), setupOnly)
    }

    suspend fun bootstrap(expected: OwnerPlan, link: CloudEnrollment, enableLinks: Boolean,
                          authorize: () -> Unit, recoveryLabel: String? = null,
                          pair: (OwnerDevice) -> Unit) = withContext(Dispatchers.IO) {
        requireOwnerSetup()
        check(expected === proposal && expected.artifact != null)
        if (recoveryLabel != null) {
            if (!expected.gated || expected.createsLibrary || expected.action != Approval.EXECUTE)
                throw SetupFailure(cloudText(R.string.cl_setup_recovery_requires))
            if (state != null && (state?.binding != expected.binding || state?.profileId != expected.profileId ||
                    state?.readerRole != null || queue.snapshot().isNotEmpty()))
                throw SetupFailure(cloudText(R.string.cl_setup_previous_connection))
        } else if (link.recoveryLabel != null) {
            throw SetupFailure(cloudText(R.string.cl_setup_resume_recovery))
        }
        val existing = link.device
        if (existing != null && (existing.binding != expected.binding || existing.profileId != expected.profileId))
            throw SetupFailure(cloudText(R.string.cl_setup_different_key))
        if (link.claimLabel != null || link.invitationId != null || link.offer != null)
            throw SetupFailure(cloudText(R.string.cl_setup_finish_invitation))
        authorize()
        checkNotNull(session).administer(expected, approved = true).use { admin ->
            authorize()
            val status = if (expected.createsLibrary) admin.initialize(expected.profileId, approved = true)
                else admin.inspect()
            require(status.binding == expected.binding && status.profileId == expected.profileId &&
                status.gated == expected.gated && status.revision % 2L == 0L)
            if (state?.rootId?.let { it != status.rootId } == true)
                throw SetupFailure(cloudText(R.string.cl_setup_folder_changed))
            save("ownerHome", expected.home)
            ownerHome = expected.home
            if (recoveryLabel != null) {
                admin.recoverPhone(status, link, recoveryLabel, true, enableLinks, authorize, pair)
                return@withContext null
            }
            if (existing == null && status.gated)
                throw SetupFailure(cloudText(R.string.cl_setup_recover_owner))
            if (existing == null) link.prepare(status.binding, status.profileId, status.rootId, approved = true)
            val device = link.device ?: throw SetupFailure(link.message ?: cloudText(R.string.cl_setup_create_reading))
            if (device.rootId != status.rootId)
                throw SetupFailure(cloudText(R.string.cl_setup_other_folder))
            authorize()
            if (!link.verified) pair(device)
            val active = admin.activate(status, device, approved = true, exclusive = true)
            if (!link.verified) {
                try {
                    admin.installCompanion(active, device, expected.home, true, authorize)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A lost reply can mean the write succeeded. Attempt restricted verification first.
                    return@withContext (e as? SetupFailure)?.reason?.let(::cloudDiagnostic)
                        ?: cloudText(R.string.cl_setup_confirm_reading)
                }
            }
            if (enableLinks) {
                try {
                    authorize()
                    admin.enableLinks(active, approved = true, exclusive = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    return@withContext cloudText(R.string.cl_setup_invitations_failed)
                }
            }
            null
        }
    }

    fun handoffSession(login: SftpLibrary, device: OwnerDevice): RemoteSetup {
        requireOwnerSetup()
        val current = requireNotNull(state)
        require(current.matchesHandoffOwner(device) && proposal == null && provider == null)
        return login.prepareRemote(bundle, TransferQueue(), libraryId = current.binding.libraryId, requireCredential = true)
    }

    fun attachHandoff(session: RemoteSetup, review: HandoffReview, recovery: Map<String, JsonObject>,
                      upgrade: (ConnectionState) -> Unit) {
        val prior = requireNotNull(state)
        require(prior.matchesHandoffOwner(review.device) && provider == null)
        if (queue.snapshot().any { it.profileKey != review.profileKey || it.libraryId != prior.binding.libraryId })
            throw SetupFailure(cloudText(R.string.cl_setup_changes_pending))
        val next = session.openHandoff(review, prior, recovery, fullAccessApproved = true, exclusive = true)
        attach(next, upgrade = upgrade, handoff = review)
    }

    fun finishHandoff() {
        val open = requireNotNull(provider)
        require(open.state.isOwnerFallback)
        try {
            open.finishHandoff()
        } finally {
            provider = null
        }
    }

    fun disconnect() {
        cancelProposal()
        provider?.close()
        provider = null
    }

    suspend fun forget() = withContext(Dispatchers.IO) {
        requireReady()
        val last = synchronized(queue) {
            check(queue.snapshot().isEmpty())
            check(prefs.edit().remove("binding").remove("ownerHome").remove("queue").remove("readerQueue").commit())
            val previous = provider
            provider = null
            ownerHome = null
            state = null
            previous
        }
        cancelProposal()
        last?.close()
        Unit
    }
}

@Composable
internal fun RemoteApproval(sftp: LibrarySftp, request: OwnerPlan) {
    if (request.updatingHelper) return
    if (request.gated && request.action == Approval.EXECUTE &&
        (sftp.enrollment.device == null || sftp.enrollment.recoveryLabel != null)) {
        OwnerRecoveryDialog(sftp, request)
        return
    }
    var acknowledged by remember(request) { mutableStateOf(false) }
    var links by remember(request) { mutableStateOf(false) }
    val label = when (request.action) {
        Approval.INSTALL -> safeStringResource(R.string.cl_setup_install)
        Approval.EXECUTE -> safeStringResource(R.string.cl_setup_manage)
        else -> safeStringResource(R.string.cl_setup_continue_sftp)
    }
    val cancel = { if (!sftp.busy) sftp.cancelRequest() }
    AlertDialog(onDismissRequest = cancel, title = { Text(label) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            with(request.binding) {
                Text("$account@$host:$port$root")
                Text(safeStringResource(R.string.cl_setup_library_id, libraryId))
            }
            if (request.createsLibrary) Text(safeStringResource(R.string.cl_setup_create_library))
            request.artifact?.let {
                if (request.action == Approval.INSTALL) {
                    Text(safeStringResource(R.string.cl_setup_install_path, "${request.home}/.local/lib/doxa-remote/gate"))
                    Text(it.architecture.target)
                    Text("SHA-256 " + it.digest, style = MaterialTheme.typography.bodySmall)
                }
                if (!request.gated) Text(safeStringResource(R.string.cl_setup_restricted))
                if (!sftp.enrollment.verified)
                    Text(safeStringResource(R.string.cl_setup_separate_reading))
                Text(safeStringResource(R.string.cl_setup_full_files), style = MaterialTheme.typography.bodySmall)
                Row {
                    Checkbox(acknowledged, { acknowledged = it }, enabled = !sftp.busy)
                    Text(safeStringResource(R.string.cl_setup_stopped_others))
                }
                Row {
                    Checkbox(links, { links = it }, enabled = !sftp.busy)
                    Text(safeStringResource(R.string.cl_setup_enable_qr))
                }
            }
            request.fallbackReason?.let { Text(cloudDiagnostic(it)) }
            if (request.mayDeclineInstall)
                TextButton({ sftp.declineInstall(request) }, enabled = !sftp.busy) { Text(safeStringResource(R.string.cl_setup_continue_sftp)) }
            if (request.warning) {
                Text(safeStringResource(R.string.cl_setup_one_writer))
                Row {
                    Checkbox(acknowledged, { acknowledged = it }, enabled = !sftp.busy)
                    Text(safeStringResource(R.string.cl_setup_only_device))
                }
            }
        }
    }, confirmButton = {
        TextButton({ sftp.approveRemote(request, acknowledged, links) },
            enabled = !sftp.busy && (acknowledged || (!request.warning && request.artifact == null))) { Text(label) }
    }, dismissButton = { TextButton(cancel, enabled = !sftp.busy) { Text(safeStringResource(R.string.cl_setup_cancel)) } })
}
