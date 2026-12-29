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

/** Presentation only. Remote identity and verification come from the verified profile inventory. */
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
    // Only a display hint for the original import. Never use it to grant a check mark,
    // remove a file or move reading data between Room IDs.
    private val separateDownloads by lazy {
        verified.mapNotNull { (key, hash) ->
            books[key]?.takeIf { key != hash && it.id == hash }?.let { hash to it.size }
        }.toMap()
    }
    fun separateImport(row: RecentFileItem): Boolean =
        row.isAvailable && row.fileSize > 0 && separateDownloads[row.bookId] == row.fileSize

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

    // Reauthenticate the reader even when a write was interrupted. The post-login
    // refresh is terminal so a second change cannot cause a reconnect loop.
    fun onAccessChange() = if (this == AFTER_LOGIN) OTHER else REFRESH

    fun acceptsSession(requested: RemoteProvider?, current: RemoteProvider?): Boolean =
        this == OTHER || (requested != null && current === requested)
}

internal class LibrarySftp(
    context: Context,
    store: AndroidBookStore,
    private val scope: CoroutineScope,
    open: (RecentFileItem) -> Unit,
) {
    private val appContext = context.applicationContext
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
    val enrollment = CloudEnrollment(context)
    val readers = ReaderLinks(context, this, scope)
    val users = LibraryUsers(this, scope)
    val handoff = OwnerHandoff(this, scope)
    val administrators = AdministratorLinks(context, this, scope)
    val invitedOwner = InvitedOwner(context, this, scope)
    val ownerInvite = OwnerInvite(this, scope)
    var linking by mutableStateOf(false)
    init { scope.coroutineContext[Job]?.invokeOnCompletion { enrollment.close() } }
    private var guard: (() -> Unit)? = null
    var deviceLogin by mutableStateOf(false)
        private set
    var accessPanel by mutableStateOf(false)
    private var generation by mutableStateOf(0)
    val formId get() = generation
    private val prefs = context.getSharedPreferences("cloud_library_v4", Context.MODE_PRIVATE)
    private var keyLogin = false
    // Only an actual login with this saved key may pair the reading credential.
    private var signedOwner: CloudKey? = null
    val signedInWithOwnerKey get() = signedOwner != null && signedOwner == vault.admin && vault.pendingAdministrator == null
    var lastKey by mutableStateOf(remote.state?.mode == Mode.RESTRICTED || remote.usedKey)
        private set

    private var attemptedResume = false
    private fun canResume(): Boolean {
        val profile = remote.state ?: return false
        if (profile.isOwnerFallback) return false
        if (profile.readerRole != null) return readers.resumes(profile)
        if (profile.mode == Mode.RESTRICTED) return enrollment.verified &&
            enrollment.device?.binding == profile.binding && enrollment.device?.rootId == profile.rootId
        val key = vault.device ?: return false
        return vault.verified && key.binding == profile.binding && key.purpose == profile.mode
    }
    var reconnectError by mutableStateOf<String?>(null)
        private set

    init {
        if (vault.forgettingOwner) runTask(cleanup = true) { forgetOwner() }
    }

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
        if (invitedOwner.pending) linking = true
        else if (remote.state?.isOwnerFallback == true) accessPanel = true
        else if (canResume()) reconnect()
        else if (readers.saved || remote.readerRole != null) readers.openReader()
        else if (enrollment.recoveryLabel != null) setup = true
        else if (enrollment.device != null) linking = true
        else if (vault.saved || vault.hasAdmin || remote.state != null) accessPanel = true
        else setup = true
    }

    private fun runTask(quiet: Boolean = false, cleanup: Boolean = false, block: suspend () -> Unit) {
        // Local key cleanup can finish even when the saved transfer queue needs repair.
        if (busy || invitedOwner.busy || ownerInvite.busy || enrollment.busy || readers.busy || administrators.showing || users.showing || handoff.showing ||
            (!cleanup && recoveryRequired())) return
        busy = true
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = if (e is SetupFailure && e.reason.matches(Regex("[A-Z_]+")))
                    "Cloud Librarian refused the request (${e.reason}). Check the device grant and SSH authorization, then reconnect."
                else cloudLoginFailure(e, keyLogin, deviceLogin)
                if (guard != null) {
                    signedOwner = null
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
        setupRemoval = null
        signedOwner = null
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

    fun approveRemote(proposal: OwnerPlan, acknowledged: Boolean, links: Boolean, recoveryLabel: String? = null) = runTask {
        finishLogin(proposal, acknowledged, links, recoveryLabel)
    }

    private suspend fun finishLogin(proposal: OwnerPlan, acknowledged: Boolean, links: Boolean = false,
                                    recoveryLabel: String? = null) {
        try {
            if (client.working) throw SetupFailure("Finish the current transfer before changing access.")
            if (!deviceLogin) requireNotNull(guard).invoke()
            if (proposal.artifact != null) {
                check(!deviceLogin && acknowledged)
                if (connected) throw SetupFailure("Disconnect before changing Cloud Librarian access.")
                if (remote.state?.mode == Mode.SFTP && !proposal.gated) client.beforeActivation()
                val signer = signedOwner
                if (recoveryLabel != null && (!signedInWithOwnerKey || readers.saved))
                    throw SetupFailure("Sign in with the saved Owner key on a phone without an existing reader connection.")
                val warning = remote.bootstrap(proposal, enrollment, links, requireNotNull(guard), recoveryLabel) { device ->
                    if (signer != null) vault.bindCompanion(signer, device, verified = false)
                }
                // Drop privileged access before testing an independent, restricted login.
                cancelRequest()
                accessPanel = false
                enrollment.verify()
                if (!enrollment.verified || enrollment.message != null) {
                    if (recoveryLabel != null) {
                        message = "The reading key was registered but sign-in failed. Check the server and retry SSH setup with the same Owner key."
                        return
                    }
                    linking = true
                    message = listOfNotNull(warning, enrollment.message,
                        "Setup is pending. Check the reading key in Link devices. If missing, install its exact public line, then verify again.").joinToString(" ")
                    return
                }
                if (signer != null) withContext(Dispatchers.IO) {
                    vault.bindCompanion(signer, requireNotNull(enrollment.device), verified = true)
                }
                connectOwner()
                if (recoveryLabel != null)
                    message = "Owner profile recovered. Revoke lost devices in Manage access and remove any lost Owner keys from authorized_keys."
                else if (warning != null) message = warning
                return
            }
            remote.approvePersonal(proposal, acknowledged, setupOnly = !deviceLogin, client.uploadCheckpoints())
            connected = remote.provider != null
            reconnectError = null
            if (deviceLogin) {
                if (!vault.verified) vault.markVerified(requireNotNull(vault.device))
                accessPanel = false
                client.refresh(afterLogin = true)
            } else {
                lastKey = keyLogin
                prefs.edit().putBoolean("usedKey", keyLogin).apply()
                accessPanel = true
            }
        } finally {
            cancelRequest()
        }
    }

    fun useOwner(quiet: Boolean = false) = runTask(quiet) { connectOwner() }

    internal suspend fun connectOwner() {
        if (!enrollment.verified) throw SetupFailure("Verify the reading key in Link devices before reconnecting.")
        // Completing a manual first-device install may finish only the already paired grant.
        if (vault.pairedWith(enrollment.device) && !vault.pairVerified) withContext(Dispatchers.IO) {
            vault.bindCompanion(requireNotNull(vault.admin), requireNotNull(enrollment.device), verified = true)
        }
        if (client.working && remote.provider != null) throw SetupFailure("Finish the current transfer before connecting.")
        keyLogin = true
        deviceLogin = true
        try {
            val old = remote.state
            remote.connectOwner(enrollment.owner()) { next -> client.rebindPersonal(next) }
            if (old?.mode == Mode.SFTP) client.clearProjection()
            connected = true
            reconnectError = null
            linking = false
            accessPanel = false
            client.refresh(afterLogin = true)
        } finally { deviceLogin = false }
    }

    fun useReader(quiet: Boolean = false) = runTask(quiet) {
        if (client.working && remote.provider != null) throw SetupFailure("Finish the current transfer before connecting.")
        keyLogin = true
        deviceLogin = true
        try {
            val changed = readers.login(interactive = linking && readers.showing && !readers.ownerPanel)
            connected = true
            reconnectError = null
            accessPanel = false
            client.refresh(afterLogin = true)
            if (changed != null) android.widget.Toast.makeText(appContext,
                "Access updated · " + changed.title + ". Previous transfers and edits remain paused.",
                android.widget.Toast.LENGTH_LONG).show()
        } finally { deviceLogin = false }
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

    fun handoffConnected() {
        check(remote.provider?.state?.isOwnerFallback == true)
        attemptedResume = true
        connected = true
        reconnectError = null
        accessPanel = false
        client.refresh(afterLogin = true)
    }

    fun disconnect() = runTask {
        if (client.working) throw SetupFailure("Wait for the current library operation to finish.")
        cancelRequest()
        attemptedResume = true
        reconnectError = null
        if (remote.provider?.state?.isOwnerFallback == true) {
            try {
                client.switchOwnerWriter { remote.finishHandoff() }
            } finally { connected = remote.provider != null }
        } else {
            withContext(Dispatchers.IO) { remote.disconnect() }
            connected = false
        }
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

    private suspend fun forgetConnection() {
        if (remote.queue.snapshot().isNotEmpty()) throw SetupFailure("Finish or cancel pending transfers before forgetting this library.")
        reconnectError = null
        cancelRequest()
        if (client.working) throw SetupFailure("Wait for the current library operation to finish.")
        forgetOwner()
        val ownerId = enrollment.device?.grantId
        if (readers.saved) readers.forgetLocal()
        if (ownerId != null) {
            enrollment.forget(confirmed = true)
            if (enrollment.device != null) throw SetupFailure("The owner key could not be removed. Check Android Keystore and retry.")
            readers.forgetApproval(ownerId)
        }
        vault.clear()
        client.forget()
        connected = false
    }

    fun upgrade() {
        if (recoveryRequired()) return
        upgradeRequested = true
        setup = true
    }

    fun declineInstall(request: OwnerPlan) = runTask {
        requireNotNull(guard).invoke()
        remote.declineInstall(request)
        continueSignIn()
    }

    fun reconnect(quiet: Boolean = false) {
        when {
            remote.state?.isOwnerFallback == true -> if (!quiet) accessPanel = true
            remote.readerRole != null -> useReader(quiet)
            remote.state?.mode == Mode.RESTRICTED -> useOwner(quiet)
            else -> reconnectPersonal(quiet)
        }
    }

    private fun reconnectPersonal(quiet: Boolean) = runTask(quiet) {
        val device = vault.device ?: throw SetupFailure("Link a device key to reconnect.")
        if (quiet && !canResume()) return@runTask
        val binding = device.binding
        if (remote.state?.binding?.let { it != binding } == true)
            throw SetupFailure("This key belongs to a different library. Forget the device key and link this library.")
        // A stale provider is cleared before the refresh task releases the work lock.
        if (client.working && remote.provider != null) throw SetupFailure("Wait for the current transfer to finish.")
        keyLogin = true
        deviceLogin = true
        check(device.purpose == Mode.SFTP && remote.state?.mode == Mode.SFTP)
        remote.prepare(vault.read(binding), offerHelper = false, requireCredential = true)
        continueSignIn()
    }

    private suspend fun continueSignIn() {
        val next = requireNotNull(remote.proposal)
        if (!deviceLogin) requireNotNull(guard).invoke()
        if (!next.needsConfirmation) finishLogin(next, false)
    }

    fun createDevice(binding: Binding) = runTask {
        require(remote.state?.mode == Mode.SFTP && remote.state?.binding == binding)
        vault.generate(binding, Mode.SFTP)
        cancelRequest()
        accessPanel = true
    }

    private suspend fun forgetOwner() {
        if (client.working) throw SetupFailure("Wait for the current library operation to finish.")
        val grant = vault.pairedGrant
        try {
            withContext(Dispatchers.IO) { vault.beginOwnerForget() }
            cancelRequest()
            if (grant != null) {
                attemptedResume = true
                reconnectError = null
                withContext(Dispatchers.IO) { remote.disconnect() }
                connected = false
            }
            vault.clear(full = true)
            if (grant != null) readers.forgetApproval(grant)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw SetupFailure("Owner key cleanup is incomplete. Check Android storage and retry Forget Owner key.")
        } finally {
            enrollment.reload()
            enrollment.clearMessage()
        }
    }

    fun forgetAccess(expected: CloudKey?, connection: Boolean, confirmedAbsent: Boolean,
                     authorize: (() -> Unit)? = null) = runTask(cleanup = !connection) {
        try {
            if (client.working || remote.provider?.state?.isOwnerFallback == true)
                throw SetupFailure("Finish all transfers and any personal SFTP session before forgetting access.")
            if (connection && remote.queue.snapshot().isNotEmpty())
                throw SetupFailure("Finish or cancel pending transfers before forgetting this library.")
            if (vault.hasAdmin && expected == null && !confirmedAbsent)
                throw SetupFailure("The saved key is unreadable. Check authorized_keys on the server before removing the local entry.")
            retireOwnerEntry(expected, { vault.admin }, confirmedAbsent, remove = { key ->
                vault.retireGenerated(key, remote.bundle, requireNotNull(authorize))
            }, local = {
                if (connection) {
                    accessPanel = false
                    forgetConnection()
                } else {
                    val paired = vault.pairedGrant != null
                    forgetOwner()
                    message = when {
                        expected?.ownsServerEntry == true && !confirmedAbsent ->
                            "Owner key removed from the server and this phone."
                        else -> "Owner key forgotten on this phone. Server entries were left unchanged."
                    } + if (paired) " Revoke the reading grant separately from another device." else ""
                }
            })
        } finally { authorization.lock() }
    }

    fun generateAdmin(target: SftpDestination) = runTask {
        authorization.guard(target).invoke()
        vault.generate(target.adminBinding(), Mode.SHELL)
        generation++
    }

    var setupRemoval by mutableStateOf<SetupRemoval?>(null)
        private set

    fun keepSetupKey(expected: SetupRemoval) {
        if (!busy && setupRemoval === expected) {
            setupRemoval = null
            authorization.lock()
        }
    }

    fun deauthorizeSetupKey(expected: SetupRemoval, exclusive: Boolean) = runTask {
        if (!setup || connected || !expected.approved(setupRemoval, vault.admin, exclusive)) return@runTask
        val target = expected.setup.target
        try {
            val guard = authorization.guard(target)
            vault.removeSetupKey(expected, remote.bundle) {
                guard()
                check(setup && !connected && expected.approved(setupRemoval, vault.admin, exclusive))
            }
            message = "Setup public key deauthorized on ${target.user}@${target.host}:${target.port}. Connect with this phone’s saved Owner key."
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            message = "Couldn’t confirm deauthorization. Check ~/.ssh/authorized_keys for ${expected.setup.fingerprint} on ${target.user}@${target.host}:${target.port}. The new Owner key is still saved."
        } finally {
            setupRemoval = null
            authorization.lock()
        }
    }

    fun installOwnerKey(target: SftpDestination, secret: String, setupKey: ByteArray? = null,
                        onSaved: (suspend (String) -> Unit)? = null) = runTask {
        if (!setup || connected || setupRemoval != null || readers.saved || invitedOwner.pending || remote.readerRole != null || remote.proposal != null)
            throw SetupFailure("Open SSH setup for this account and finish any pending connection before adding a key.")
        // runTask starts undispatched. Take ownership of a copy before the picker clears its buffer.
        val bytes = setupKey?.copyOf()
        val checkAccess = authorization.guard(target)
        keyLogin = bytes != null
        try {
            val source = vault.provisionAdministrator(target, secret, checkAccess, remote.bundle, bytes)
            bytes?.fill(0)
            checkAccess()
            if (bytes == null) onSaved?.invoke(secret)
            lastKey = true
            generation++
            if (source == null) {
                message = "Owner key verified. Use the saved key to connect. Password login is still enabled on the server."
            } else {
                try {
                    setupRemoval = vault.inspectSetupKey(source, remote.bundle, checkAccess)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    message = "Owner key verified. Doxa couldn’t confirm a single unrestricted entry for the setup key. Nothing was removed. Connect with the saved Owner key and check ~/.ssh/authorized_keys manually if you want to revoke the setup key."
                }
            }
        } finally {
            bytes?.fill(0)
            authorization.lock()
        }
    }

    fun connect(target: SftpDestination, secret: String, key: ByteArray? = null,
                mode: Mode = Mode.SFTP, reuse: Boolean = false,
                onPasswordAccepted: (suspend (String) -> Unit)? = null, challenge: (String) -> Unit) {
        runTask {
            val bytes = key?.copyOf()
            deviceLogin = false
            keyLogin = reuse || bytes != null
            try {
                if (target.fingerprint == null) {
                    remote.prepare(target.client("", null), offerHelper = false)
                    throw SetupFailure("Check the server fingerprint before signing in.")
                }
                val checkAccess = authorization.guard(target)
                guard = checkAccess
                checkAccess()
                val login = when {
                    reuse -> vault.fullLogin(target.adminBinding(), checkAccess)
                    bytes == null -> target.client(secret, null)
                    else -> target.setupKeyLogin(bytes, secret, checkAccess)
                }
                checkAccess()
                signedOwner = if (reuse) requireNotNull(vault.admin) else null
                if (!keyLogin && secret.isEmpty()) throw SetupFailure("Enter the SSH password or choose an Owner key.")
                remote.prepare(login, offerHelper = mode == Mode.SHELL, requireCredential = true)
                if (!keyLogin && onPasswordAccepted != null) {
                    checkAccess()
                    onPasswordAccepted(secret)
                }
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
