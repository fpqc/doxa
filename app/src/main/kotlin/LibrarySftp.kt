package io.github.fpqc.doxa

import android.content.Context
import androidx.compose.runtime.*
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.getUri
import io.github.fpqc.doxa.cloudlibrary.*
import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

internal val LocalSftp = staticCompositionLocalOf<LibrarySftp?> { null }

internal data class SftpDestination(
    val host: String = "", val port: Int = 22, val user: String = "", val folder: String = "/",
    val fingerprint: String? = null,
) {
    // Administration is scoped to the pinned account and root before a new library has a UUID.
    fun adminBinding() = Binding(host, port, user, requireNotNull(fingerprint), folder,
        "00000000-0000-4000-8000-000000000000")
    fun client(password: String, key: ByteArray?) = SftpLibrary(host, port, user, folder, fingerprint, password, key)
}

/** Presentation only. Remote identity and verification come from the v3 inventory. */
internal data class RemoteBook(
    val id: String, val name: String, val title: String?, val author: String?, val format: String, val size: Long,
)

internal data class SftpCatalog(
    val destination: SftpDestination = SftpDestination(),
    val books: Map<String, RemoteBook> = emptyMap(),
    val covers: Map<String,String> = emptyMap(),
    val hidden: Set<String> = emptySet(),
    val verified: Map<String, String> = emptyMap(),
    val libraryId: String? = null,
) {
    fun downloadedIds(): Set<String> {
        val revisions = books.values.mapTo(hashSetOf()) { it.id }
        return verified.filterValues { it in revisions }.keys
    }
    fun merge(local: List<RecentFileItem>): List<RecentFileItem> {
        if (books.isEmpty()) return local
        val known = local.mapTo(mutableSetOf()) { it.bookId }
        val mapped = verified.filterKeys { it in known }.values.toSet()
        val visible = local.filterNot { it.bookId in hidden }.map { row ->
            val book = books[row.bookId]
            if (row.isAvailable || book == null) row
            else row.copy(title = book.title, author = book.author, coverImagePath = covers[row.bookId] ?: row.coverImagePath)
        }
        return visible + books.mapNotNull { (key, book) ->
            if (key in hidden || key in known || book.id in mapped) null else book.row(key)?.copy(coverImagePath = covers[key])
        }
    }
}

internal fun RemoteBook.row(key: String): RecentFileItem? {
    val type = if (format=="UNKNOWN") FileType.UNKNOWN else ANDROID_READABLE_FILE_TYPES.find { it.name == format } ?: return null
    return RecentFileItem(key, null, type, name, 0L, title = title, author = author,
        fileSize = size, isRecent = false, isAvailable = false)
}

internal fun AndroidBookStore.libraryBooks(sftp: LibrarySftp?) =
    if (sftp == null) getRecentFilesFlow() else kotlinx.coroutines.flow.combine(getRecentFilesFlow(), sftp.catalog) { local, catalog ->
        withContext(Dispatchers.Default) { catalog.merge(local) }
    }

// Every successful login refreshes the newly attached catalog. That refresh is also
// the single retry for an interrupted reading session. Never replay the failed lambda.
internal enum class LibraryAction {
    READING, REFRESH, AFTER_LOGIN, OTHER;

    fun canReconnect(savedKey: Boolean, busy: Boolean): Boolean =
        savedKey && !busy && (this == READING || this == REFRESH)

    fun acceptsSession(requested: RemoteProvider?, current: RemoteProvider?): Boolean =
        this == OTHER || (requested != null && current === requested)
}

internal class LibrarySftp(
    context: Context,
    store: AndroidBookStore,
    private val scope: CoroutineScope,
    open: (RecentFileItem) -> Unit,
) {
    val remote = RemoteLibrarySetup(context, scope)
    val catalog = MutableStateFlow(SftpCatalog())
    var connected by mutableStateOf(false)
        private set
    var setup by mutableStateOf(false)
    var upgradeRequested by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    val transfers = TransferDisplay(scope)

    val client = PrimaryLibrary(context, store, scope, this, remote, open)

    val vault = CloudVault(context)
    val authorization = CloudAuthorization()
    private var guard: (() -> Unit)? = null
    var deviceLogin by mutableStateOf(false)
        private set
    var accessPanel by mutableStateOf(false)
    private var generation by mutableStateOf(0)
    val formId get() = generation
    private val prefs = context.getSharedPreferences("cloud_library_v3", Context.MODE_PRIVATE)
    private var keyLogin = false
    var lastKey by mutableStateOf(remote.state?.mode == Mode.RESTRICTED || remote.usedKey)
        private set

    private var attemptedResume = false
    private fun canResume(): Boolean {
        val key = vault.device ?: return false
        val profile = remote.state ?: return false
        return vault.verified && key.binding == profile.binding && key.purpose == profile.mode
    }
    var reconnectError by mutableStateOf<String?>(null)
        private set

    fun onLibraryShown() {
        if (attemptedResume || connected || !canResume() || busy || setup) return
        attemptedResume = true
        reconnect(quiet = true)
    }

    private fun recoveryRequired(): Boolean {
        val error = remote.restoreError ?: return false
        message = error
        return true
    }

    fun requireSignIn() {
        if (recoveryRequired()) return
        if (canResume()) reconnect()
        else if (vault.saved || vault.hasAdmin || remote.state != null) accessPanel = true
        else setup = true
    }

    private fun runTask(quiet: Boolean = false, block: suspend () -> Unit) {
        // Also guard forget and clearSignIn before either can touch the vault.
        if (busy || recoveryRequired()) return
        busy = true
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = cloudLoginFailure(e, keyLogin, deviceLogin)
                if (guard != null) {
                    guard = null
                    remote.cancelProposal()
                    authorization.lock()
                }
                if (quiet) reconnectError = reason else message = reason
            } finally {
                busy = false
            }
        }
    }

    fun cancelRequest() {
        guard = null
        deviceLogin = false
        remote.cancelProposal()
        upgradeRequested = false
        setup = false
        authorization.lock()
    }

    fun lockAdmin() {
        authorization.lock()
        if (!busy && setup) cancelRequest()
    }

    fun approveRemote(proposal: Proposal, acknowledged: Boolean) = runTask {
        finishLogin(proposal, acknowledged)
    }

    private suspend fun finishLogin(proposal: Proposal, acknowledged: Boolean) {
        try {
            if (!deviceLogin) requireNotNull(guard).invoke()
            remote.approve(proposal, acknowledged, setupOnly = !deviceLogin)
            connected = remote.provider != null
            reconnectError = null
            if (deviceLogin) {
                if (!vault.verified) vault.markVerified(requireNotNull(vault.device))
                accessPanel = false
                client.refresh(afterLogin = true)
            } else {
                lastKey = keyLogin
                prefs.edit().putBoolean("usedKey", keyLogin).apply()
                if (proposal.action == Approval.UNINSTALL) message = "Cloud Librarian version removed. Library kept."
                else accessPanel = true
            }
        } finally {
            cancelRequest()
        }
    }

    internal suspend fun lostConnection(failed: RemoteProvider?, action: LibraryAction): Boolean {
        if (failed == null || remote.provider !== failed) return action != LibraryAction.OTHER
        remote.disconnect()
        return withContext(Dispatchers.Main) {
            // A connection established while the old channel closed owns its own refresh.
            if (remote.provider != null) return@withContext true
            connected = false
            if (action.canReconnect(canResume(), busy)) {
                reconnect()
                true
            } else false
        }
    }

    fun disconnect() = runTask {
        if (client.working) throw SetupFailure("Wait for the current library operation to finish.")
        cancelRequest()
        attemptedResume = true
        reconnectError = null
        withContext(Dispatchers.IO) { remote.disconnect() }
        connected = false
    }

    fun clearSignIn() = runTask {
        if (client.working) throw SetupFailure("Wait for the current library operation to finish.")
        cancelRequest()
        reconnectError = null
        withContext(Dispatchers.IO) { remote.disconnect() }
        connected = false
        vault.clear()
        message = "Device key forgotten. Profile and downloads kept. Revoke the old public key on the server."
    }

    fun forgetRemote() = runTask {
        if (remote.queue.snapshot().isNotEmpty()) throw SetupFailure("Finish or cancel pending transfers before forgetting this library.")
        reconnectError = null
        cancelRequest()
        vault.clear()
        vault.clear(full = true)
        client.forget()
        connected = false
    }

    fun upgrade() {
        if (recoveryRequired()) return
        upgradeRequested = true
        setup = true
    }

    fun declineInstall(request: Proposal) = runTask {
        requireNotNull(guard).invoke()
        remote.declineInstall(request)
        continueSignIn()
    }

    fun reconnect(quiet: Boolean = false) = runTask(quiet) {
        val device = vault.device ?: throw SetupFailure("Link a device key to reconnect.")
        if (quiet && !canResume()) return@runTask
        val binding = device.binding
        if (remote.state?.binding?.let { it != binding } == true)
            throw SetupFailure("This key belongs to a different library. Forget the device key and link this library.")
        // A stale provider is cleared before the refresh task releases the work lock.
        if (client.working && remote.provider != null) throw SetupFailure("Wait for the current transfer to finish.")
        keyLogin = true
        deviceLogin = true
        remote.prepare(vault.read(binding), device.purpose, binding.libraryId, null, deviceOnly = true)
        continueSignIn()
    }

    private suspend fun continueSignIn() {
        val next = requireNotNull(remote.proposal)
        if (!deviceLogin) requireNotNull(guard).invoke()
        if (!next.needsConfirmation) finishLogin(next, false)
    }

    fun createDevice(binding: Binding, mode: Mode, launcher: String?) = runTask {
        require(mode != Mode.SHELL)
        if (mode == Mode.RESTRICTED) {
            val path = launcher.orEmpty()
            if (Architecture.entries.none { arch ->
                    val entry = remote.artifact(arch)
                    path.endsWith("/" + entry.path) && (remote.state?.activeDigest?.let { it == entry.digest } != false)
                }) throw SetupFailure("Use the absolute path to the current Cloud Librarian executable, including its version directory.")
        }
        vault.generate(binding, mode, launcher)
        cancelRequest()
        accessPanel = true
    }

    fun clearAdmin() = runTask {
        cancelRequest()
        vault.clear(full = true)
        message = "Full-access key forgotten on this device. Remove its authorized_keys line on the server to revoke access."
    }

    fun generateAdmin(target: SftpDestination) = runTask {
        authorization.guard(target).invoke()
        vault.generate(target.adminBinding(), Mode.SHELL)
        generation++
    }

    fun connect(target: SftpDestination, secret: String, key: ByteArray? = null,
                mode: Mode = Mode.SFTP, removal: ArtifactRecord? = null,
                reuse: Boolean = false, save: Boolean = false, challenge: (String) -> Unit) {
        // Copy before returning to the UI so it can erase the picker buffer immediately.
        if (busy || recoveryRequired()) return
        val bytes = key?.copyOf()
        deviceLogin = false
        keyLogin = reuse || bytes != null
        runTask {
            try {
                if (target.fingerprint == null) {
                    remote.prepare(target.client("", null), mode, "", null)
                    throw SetupFailure("Check the server fingerprint before signing in.")
                }
                val checkAccess = authorization.guard(target)
                guard = checkAccess
                checkAccess()
                val login = when {
                    reuse -> vault.fullLogin(target.adminBinding(), checkAccess)
                    bytes == null -> target.client(secret, null)
                    else -> {
                        val identity = withContext(Dispatchers.IO) { importSshIdentity(bytes, secret) }
                            ?: throw SetupFailure("Use an RSA or P-256 Full-access key.")
                        checkAccess()
                        if (save) {
                            vault.generate(target.adminBinding(), Mode.SHELL, imported = identity)
                            vault.fullLogin(target.adminBinding(), checkAccess)
                        } else with(target) {
                            SftpLibrary(host, port, user, folder, fingerprint, "",
                                signer = SshSigner(identity.key, identity.blob, checkAccess))
                        }
                    }
                }
                checkAccess()
                remote.prepare(login, mode, "", removal)
                continueSignIn()
            } catch (e: UntrustedServer) {
                if (target.fingerprint != null) throw e
                challenge(e.fingerprint)
            } finally {
                bytes?.fill(0)
            }
        }
    }

    fun refresh() = client.refresh()
    fun added(ids: List<String>) = client.added(ids)
    fun request(books: List<RecentFileItem>, read: Boolean = false) = client.request(books, read)
    fun remove(items: List<RecentFileItem>, permanent: Boolean) = client.remove(items, permanent)

    fun downloadOnOpen(item: RecentFileItem): Boolean {
        if (item.isAvailable || item.bookId !in catalog.value.books) return false
        request(listOf(item), read = true)
        return true
    }

    fun canRemove(items: List<RecentFileItem>): Boolean {
        val state = catalog.value
        return state.libraryId != null && items.isNotEmpty() && items.all { item ->
            val book = state.books[item.bookId]
            book != null && !item.isOpdsStream() && item.sourceFolderUri == null &&
                (!item.isAvailable || (item.getUri()?.scheme in setOf("file","content") && state.verified[item.bookId] == book.id))
        }
    }
}
