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
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/** Preferences hold only non-secret bindings and queue identities. CloudVault is separate. */
internal class RemoteLibrarySetup(context: Context, scope: CoroutineScope, connected: RemoteProvider? = null) {
    private val prefs = context.getSharedPreferences("cloud_library_v4", Context.MODE_PRIVATE)
    private val bundle = HelperBundle { context.assets.open("doxa-remote/$it") }
    private data class SavedSetup(val state: ConnectionState?, val queue: List<Pending>, val usedKey: Boolean)

    // The profile and transfer log are one recovery unit. Never attach a
    // partially decoded queue to another library or write an empty replacement.
    private fun restore(connected: RemoteProvider?): SavedSetup {
        val profile = connected?.state ?: prefs.getString("binding", null)?.let {
            Json.decodeFromString<ConnectionState>(it)
        }
        val pending = Json.decodeFromString<List<Pending>>(prefs.getString("queue", null) ?: "[]")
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
    val queue: TransferQueue
    private fun requireReady() {
        restoreError?.let { throw SetupFailure(it) }
    }
    private fun save(key: String, value: String?) {
        requireReady()
        check(prefs.edit().putString(key, value).commit())
    }
    var state by mutableStateOf<ConnectionState?>(null)
        private set
    var proposal by mutableStateOf<OwnerPlan?>(null)
        private set
    private var session: RemoteSetup? = null
    var provider by mutableStateOf<RemoteProvider?>(null)
        private set

    init {
        val saved = try {
            restore(connected)
        } catch (_: Exception) {
            // Decoder messages may contain private profile or book details.
            null
        }
        restoreError = if (saved == null)
            "Cloud Library paused. Doxa couldn’t read the saved connection or transfer queue. " +
                "Your local books are available and the saved data is unchanged. " +
                "Update Doxa and restart. If this continues, report the issue without clearing app data."
        else null
        state = saved?.state
        usedKey = saved?.usedKey ?: false
        queue = TransferQueue(saved?.queue.orEmpty()) { save("queue", Json.encodeToString(it)) }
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

    suspend fun prepare(client: SftpLibrary, offerHelper: Boolean) {
        requireReady()
        cancelProposal()
        withContext(Dispatchers.IO) {
            val setup = client.prepareRemote(bundle, queue, libraryId = state?.binding?.libraryId ?: UUID.randomUUID().toString())
            try {
                val next = setup.planOwner(offerHelper, state)
                session = setup
                proposal = next
            } catch (e: Throwable) {
                setup.close()
                throw e
            }
        }
    }

    suspend fun declineInstall(expected: OwnerPlan) = withContext(Dispatchers.IO) {
        check(expected === proposal && expected.mayDeclineInstall)
        proposal = checkNotNull(session).planOwner(false, state)
    }

    var ownerHome by mutableStateOf(prefs.getString("ownerHome", null))
        private set

    private fun attach(next: RemoteProvider, setupOnly: Boolean = false,
                       upgrade: ((ConnectionState) -> Unit)? = null) {
        var close = true
        try {
            val updated = next.state
            require(updated.profileKey != null && updated.profileId != null)
            val old = state
            if (old != null && old != updated) {
                if (old.binding != updated.binding || old.profileId != updated.profileId ||
                    old.mode != Mode.SFTP || updated.mode != Mode.RESTRICTED || queue.snapshot().isNotEmpty())
                    throw SetupFailure("A different device or profile owns this library. Finish pending transfers and forget the old connection before linking again.")
                requireNotNull(upgrade).invoke(updated)
            }
            save("binding", Json.encodeToString(updated))
            provider?.close()
            state = updated
            provider = if (setupOnly) null else next
            close = setupOnly
        } finally {
            if (close) next.close()
        }
    }

    suspend fun connectOwner(owner: OwnerEnrollment, upgrade: (ConnectionState) -> Unit) = withContext(Dispatchers.IO) {
        requireReady()
        val device = owner.device
        state?.let { prior ->
            if (prior.binding != device.binding || prior.profileId != device.profileId ||
                (prior.mode == Mode.RESTRICTED && prior.rootId != device.rootId))
                throw SetupFailure("Check the saved library and owner identity before reconnecting.")
        }
        attach(owner.openProvider(queue), upgrade = upgrade)
    }

    suspend fun approvePersonal(expected: OwnerPlan, acknowledged: Boolean, setupOnly: Boolean,
                                recovery: Map<String, JsonObject>) = withContext(Dispatchers.IO) {
        requireReady()
        check(expected === proposal && expected.artifact == null)
        attach(checkNotNull(session).openPersonal(expected, acknowledged || !expected.warning, recovery), setupOnly)
    }

    suspend fun bootstrap(expected: OwnerPlan, link: CloudEnrollment, enableLinks: Boolean,
                          authorize: () -> Unit) = withContext(Dispatchers.IO) {
        requireReady()
        check(expected === proposal && expected.artifact != null)
        val existing = link.device
        if (existing != null && (existing.binding != expected.binding || existing.profileId != expected.profileId))
            throw SetupFailure("This phone already has an owner key for another library. Check Link devices before changing servers.")
        authorize()
        checkNotNull(session).administer(expected, approved = true).use { admin ->
            authorize()
            val status = if (expected.createsLibrary) admin.initialize(expected.profileId, approved = true)
                else admin.inspect()
            require(status.binding == expected.binding && status.profileId == expected.profileId &&
                status.gated == expected.gated && status.revision % 2L == 0L)
            if (state?.rootId?.let { it != status.rootId } == true)
                throw SetupFailure("The library folder identity changed. Check the original server before reconnecting.")
            save("ownerHome", expected.home)
            ownerHome = expected.home
            if (existing == null && status.gated)
                throw SetupFailure("Cloud Librarian is active. Scan an invitation from another owner device in Link devices.")
            if (existing == null) link.prepare(status.binding, status.profileId, status.rootId, approved = true)
            val device = link.device ?: throw SetupFailure(link.message ?: "Could not create the owner key. Check Android Keystore.")
            authorize()
            val active = admin.activate(status, device, approved = true, exclusive = true)
            if (enableLinks) {
                authorize()
                try {
                    admin.enableLinks(active, approved = true, exclusive = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    throw SetupFailure("Owner access activated. QR setup was not confirmed. Finish the public key step in Link devices. Check ~/.ssh/authorized_keys (0600, .ssh 0700, 65,536 bytes maximum) for duplicate keys or damaged Doxa markers. Stop other key updates and retry from Manage access.")
                }
            }
        }
    }

    fun disconnect() {
        cancelProposal()
        provider?.close()
        provider = null
    }

    suspend fun forget() = withContext(Dispatchers.IO) {
        requireReady()
        check(queue.snapshot().isEmpty())
        cancelProposal()
        provider?.close()
        provider = null
        save("binding", null)
        save("ownerHome", null)
        ownerHome = null
        state = null
    }
}

@Composable
internal fun RemoteApproval(sftp: LibrarySftp, request: OwnerPlan) {
    var acknowledged by remember(request) { mutableStateOf(false) }
    var links by remember(request) { mutableStateOf(false) }
    val label = when (request.action) {
        Approval.INSTALL -> "Install Cloud Librarian"
        Approval.EXECUTE -> "Manage Cloud Librarian"
        else -> "Continue with SFTP"
    }
    val cancel = { if (!sftp.busy) sftp.cancelRequest() }
    AlertDialog(onDismissRequest = cancel, title = { Text(label) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            with(request.binding) {
                Text("$account@$host:$port$root")
                Text("Library $libraryId")
            }
            if (request.createsLibrary) Text("Create a new Doxa library in this empty directory.")
            request.artifact?.let {
                if (request.action == Approval.INSTALL) {
                    Text("Install the verified helper in ${request.home}/.local/lib/doxa-remote/gate.")
                    Text(it.architecture.target)
                    Text("SHA-256 " + it.digest, style = MaterialTheme.typography.bodySmall)
                }
                if (!request.gated)
                    Text("Create the first owner device key and activate restricted access. This ends direct SFTP access. You’ll add one public key line to the server.")
                Text("Full access can change unrelated files on this account. We recommend a separate account in an isolated container or VM.", style = MaterialTheme.typography.bodySmall)
                Row {
                    Checkbox(acknowledged, { acknowledged = it }, enabled = !sftp.busy)
                    Text("I control this account and have stopped other writers.")
                }
                Row {
                    Checkbox(links, { links = it }, enabled = !sftp.busy)
                    Text("Enable QR invitations. Allow Doxa to manage a marked section of ~/.ssh/authorized_keys. Keep other tools from editing this file during Doxa key updates.")
                }
            }
            request.fallbackReason?.let { Text(it) }
            if (request.mayDeclineInstall)
                TextButton({ sftp.declineInstall(request) }, enabled = !sftp.busy) { Text("Continue with SFTP") }
            if (request.warning) {
                Text(SINGLE_WRITER_WARNING)
                Row {
                    Checkbox(acknowledged, { acknowledged = it }, enabled = !sftp.busy)
                    Text("I will use one writing device at a time.")
                }
            }
        }
    }, confirmButton = {
        TextButton({ sftp.approveRemote(request, acknowledged, links) },
            enabled = !sftp.busy && (acknowledged || (!request.warning && request.artifact == null))) { Text(label) }
    }, dismissButton = { TextButton(cancel, enabled = !sftp.busy) { Text("Cancel") } })
}
