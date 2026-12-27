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
    private var pending: ImportedIdentity? = null
    private val prefs = context.getSharedPreferences("cloud_library_v3", Context.MODE_PRIVATE)
    private var keyLogin = false
    var lastKey by mutableStateOf(remote.state?.mode == Mode.RESTRICTED || remote.usedKey)
        private set

    private var attemptedResume = false
    private var usingSavedKey = false
    var reconnectError by mutableStateOf<String?>(null)
        private set

    fun onLibraryShown() {
        if (attemptedResume || connected || !vault.saved || remote.state == null || busy || setup) return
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
        if (vault.saved && remote.state != null) reconnect() else setup = true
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
                val reason = cloudLoginFailure(e, keyLogin)
                if (quiet) reconnectError = reason else message = reason
            } finally {
                busy = false
            }
        }
    }

    fun cancelRequest() {
        pending = null
        usingSavedKey = false
        remote.cancelProposal()
        upgradeRequested = false
        setup = false
    }

    fun approveRemote(proposal: Proposal, acknowledged: Boolean) = runTask {
        finishLogin(proposal, acknowledged)
    }

    private suspend fun finishLogin(proposal: Proposal, acknowledged: Boolean, silent: Boolean = false) {
        try {
            remote.approve(proposal, acknowledged)
            connected = remote.provider != null
            var notice: String? = null
            if (connected) {
                reconnectError = null
                if (!usingSavedKey && vault.saved) {
                    notice = "Connected for this session. Your saved SSH key is unchanged."
                } else if (!usingSavedKey) {
                    lastKey = keyLogin
                    prefs.edit().putBoolean("usedKey", keyLogin).apply()
                    val identity = pending
                    if (identity != null) {
                        try {
                            vault.save(proposal.binding, identity)
                        } catch (e: CancellationException) { throw e }
                          catch (_: Exception) {
                            notice = "Connected for this session. Android couldn't save this key. Choose the key again next time."
                        }
                    } else if (keyLogin) {
                        notice = "Connected for this session. For automatic sign-in use RSA or ECDSA P-256."
                    }
                }
                client.refresh(afterLogin = true)
            }
            if (!silent || notice != null) message = notice ?: when {
                proposal.action == Approval.UNINSTALL -> "Helper removed. Library kept."
                remote.provider?.readOnly == true -> "Connected read-only"
                else -> "Cloud Library connected"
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
            if (action.canReconnect(vault.saved, busy)) {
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
        message = "SSH key deleted. Connection profile and downloads kept."
    }

    fun forgetRemote() = runTask {
        if (remote.queue.snapshot().isNotEmpty()) throw SetupFailure("Finish or cancel pending transfers before forgetting this library.")
        reconnectError = null
        vault.clear()
        client.forget()
        connected = false
    }

    fun upgrade() {
        if (recoveryRequired()) return
        if (vault.saved) configureWithSavedKey(Mode.SHELL, null)
        else {
            upgradeRequested = true
            setup = true
        }
    }

    fun declineInstall(request: Proposal) = runTask {
        try {
            remote.declineInstall(request)
            continueSignIn()
        } catch (e: Exception) {
            cancelRequest()
            throw e
        }
    }

    fun configureWithSavedKey(mode: Mode, removal: ArtifactRecord?) = runTask {
        val binding = requireNotNull(remote.state).binding
        keyLogin = true
        remote.prepare(vault.read(binding), mode, binding.libraryId, removal)
        usingSavedKey = true
        continueSignIn()
    }

    fun reconnect(quiet: Boolean = false) = runTask(quiet) {
        val prior = remote.state ?: return@runTask
        val binding = prior.binding
        keyLogin = true
        remote.prepare(vault.read(binding), prior.mode, binding.libraryId, null)
        usingSavedKey = true
        continueSignIn()
    }

    private suspend fun continueSignIn() {
        val next = requireNotNull(remote.proposal)
        if (!next.needsConfirmation) finishLogin(next, false, silent = true)
    }

    fun connect(target: SftpDestination, secret: String, key: ByteArray? = null,
                mode: Mode = Mode.SFTP, id: String = "", removal: ArtifactRecord? = null,
                challenge: (String) -> Unit) = runTask {
        usingSavedKey = false
        keyLogin = key != null
        val bytes = key?.copyOf()
        try {
            val identity = if (bytes != null && target.fingerprint != null)
                withContext(Dispatchers.IO) { importSshIdentity(bytes, secret) } else null
            val login = when {
                target.fingerprint == null -> target.client("", null)
                identity == null -> target.client(secret, bytes)
                else -> with(target) { SftpLibrary(host, port, user, folder, fingerprint, "",
                    signer = SshSigner(identity.key, identity.blob)) }
            }
            remote.prepare(login, mode, id, removal)
            if (removal == null) pending = identity
            continueSignIn()
        } catch (e: UntrustedServer) {
            if (target.fingerprint != null) throw e
            challenge(e.fingerprint)
        } finally {
            bytes?.fill(0)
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
