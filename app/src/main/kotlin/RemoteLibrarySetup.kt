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
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/** Preferences hold only non-secret bindings and queue identities. CloudVault is separate. */
internal class RemoteLibrarySetup(context: Context, scope: CoroutineScope, connected: RemoteProvider? = null) {
    private val prefs = context.getSharedPreferences("cloud_library_v3", Context.MODE_PRIVATE)
    private val bundle = HelperBundle { context.assets.open("doxa-remote/$it") }
    fun artifact(arch: Architecture) = bundle.artifact(arch)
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
    var proposal by mutableStateOf<Proposal?>(null)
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

    suspend fun prepare(client: SftpLibrary, mode: Mode, id: String, removal: ArtifactRecord?, deviceOnly: Boolean = false) {
        requireReady()
        cancelProposal()
        withContext(Dispatchers.IO) {
            val setup = client.prepareRemote(bundle, queue, state, state?.binding?.libraryId ?:
                if (mode == Mode.RESTRICTED || deviceOnly) id else UUID.randomUUID().toString())
            try {
                val next = if (removal == null) setup.propose(mode, allowLimitedAccount = true, deviceOnly = deviceOnly) else setup.removal(removal)
                session = setup
                proposal = next
            } catch (e: Throwable) {
                setup.close()
                throw e
            }
        }
    }

    suspend fun declineInstall(expected: Proposal) = withContext(Dispatchers.IO) {
        check(expected === proposal && expected.mayDeclineInstall)
        proposal = checkNotNull(session).propose(Mode.SFTP)
    }

    var deviceLauncher by mutableStateOf(prefs.getString("librarianPath", null))
        private set

    suspend fun approve(expected: Proposal, acknowledged: Boolean, setupOnly: Boolean = false) = withContext(Dispatchers.IO) {
        requireReady()
        check(expected === proposal)
        val setup = checkNotNull(session)
        var next: RemoteProvider? = null
        try {
            val path = if (setupOnly) setup.deviceLauncher(expected) else deviceLauncher
            val updated = if (expected.action == Approval.UNINSTALL) setup.uninstall(expected)
                else setup.accept(expected, acknowledged).also { next = it }.state
            check(prefs.edit().putString("binding", Json.encodeToString(updated))
                .putString("librarianPath", path).commit())
            deviceLauncher = path
            provider?.close()
            state = updated
            // Setup can inspect, install or initialize. Only a separate device login can start the queue.
            provider = if (setupOnly) null else next
            if (!setupOnly) next = null
        } finally {
            next?.close()
            cancelProposal()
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
        save("librarianPath", null)
        deviceLauncher = null
        state = null
    }
}

@Composable
internal fun RemoteApproval(sftp: LibrarySftp, request: Proposal) {
    var acknowledged by remember(request) { mutableStateOf(false) }
    val label = when (request.action) {
        Approval.INSTALL -> "Install Cloud Librarian"
        Approval.UPDATE -> "Update Cloud Librarian"
        Approval.EXECUTE -> "Run Cloud Librarian"
        Approval.SFTP_ONLY -> "Continue with SFTP"
        Approval.FORCED -> "Connect with restricted key"
        Approval.UNINSTALL -> "Uninstall Cloud Librarian"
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
                Text("Cloud Librarian checks your books and keeps the catalog up to date. Doxa runs it over SSH as needed. Older versions stay installed.")
                Text(it.architecture.target)
                Text("SHA-256 " + it.digest)
                Text("~/" + it.path)
            }
            request.removal?.let {
                Text("Remove only this Cloud Librarian version and its empty version directory. Keep the library and SSH configuration.")
                Text("~/" + it.path)
            }
            request.fallbackReason?.let { Text(it) }
            if (request.mayDeclineInstall) {
                Text("You can use SFTP without installing Cloud Librarian and upgrade later.")
                TextButton({ sftp.declineInstall(request) }, enabled = !sftp.busy) { Text("Continue with SFTP") }
            }
            if (request.warning) {
                Text(SINGLE_WRITER_WARNING)
                Row {
                    Checkbox(acknowledged, { acknowledged = it }, enabled = !sftp.busy)
                    Text("I will use one writing device at a time.")
                }
            }
        }
    }, confirmButton = {
        TextButton({ sftp.approveRemote(request, acknowledged) },
            enabled = !sftp.busy && (!request.warning || acknowledged)) { Text(label) }
    }, dismissButton = { TextButton(cancel, enabled = !sftp.busy) { Text("Cancel") } })
}
