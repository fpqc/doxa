package io.github.fpqc.doxa

import android.content.Context
import androidx.compose.runtime.*
import androidx.core.net.toUri
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.getUri
import io.github.fpqc.doxa.cloudlibrary.*
import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

internal val LocalSftp = staticCompositionLocalOf<LibrarySftp?> { null }

@Serializable
internal data class SftpDestination(
    val host: String = "", val port: Int = 22, val user: String = "", val folder: String = "/",
    val fingerprint: String? = null,
) {
    fun client(password: String, key: ByteArray?) = SftpLibrary(host, port, user, folder, fingerprint, password, key)
}

@Serializable
internal data class SftpCatalog(
    val destination: SftpDestination = SftpDestination(),
    val books: Map<String, RemoteBook> = emptyMap(),
    val covers: Map<String,String> = emptyMap(),
    val hidden: Set<String> = emptySet(),
    val verified: Map<String, String> = emptyMap(),
    val autoSince: Long? = null,
    val libraryId: String? = null,
    val legacy: Boolean = false,
    val bulkDownload: BulkDownload = BulkDownload.SFTP,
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
    val type = ANDROID_READABLE_FILE_TYPES.find { it.name == format } ?: return null
    return RecentFileItem(key, null, type, name, 0L, title = title, author = author,
        fileSize = size, isRecent = false, isAvailable = false)
}

internal fun AndroidBookStore.libraryBooks(sftp: LibrarySftp?) =
    if (sftp == null) getRecentFilesFlow() else kotlinx.coroutines.flow.combine(getRecentFilesFlow(), sftp.catalog) { local, catalog ->
        withContext(Dispatchers.Default) { catalog.merge(local) }
    }

internal class LibrarySftp(
    private val context: Context,
    private val store: AndroidBookStore,
    private val scope: CoroutineScope,
    private val open: (RecentFileItem) -> Unit,
) {
    private val prefs = context.getSharedPreferences("sftp_library_v1", Context.MODE_PRIVATE)
    val remote = if (BuildConfig.FLAVOR == "libre") RemoteLibrarySetup(context, scope) else null
    val catalog = MutableStateFlow(SftpCatalog())
    val client = remote?.let { PrimaryLibrary(context, store, scope, this, it, open) }
    private var password: String? = null
    private var privateKey: ByteArray? = null
    var connected by mutableStateOf(false)
        private set
    var setup by mutableStateOf(false)
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    internal var failure: Exception? = null
        private set
    val progress = mutableStateMapOf<String, Float>()
    var pending by mutableStateOf<List<RecentFileItem>>(emptyList())
        private set
    private var openAfter = false
    private var importsPending = false
    private val loaded = scope.async(Dispatchers.IO) {
        val saved = if (remote == null) prefs.getString("catalog", null) else null
        if (saved != null) catalog.value = Json.decodeFromString<SftpCatalog>(saved)
    }

    private suspend fun save(value: SftpCatalog) {
        withContext(Dispatchers.IO) {
            check(prefs.edit().putString("catalog", Json.encodeToString(value)).commit())
        }
        catalog.value = value
    }

    // The UI serializes tasks. Keep the authenticated transport across adjacent requests.
    private var connection: SftpConnection? = null
    private var cache: CatalogCache? = null
    private var idle: Job? = null

    @androidx.annotation.VisibleForTesting(otherwise = androidx.annotation.VisibleForTesting.PRIVATE)
    internal suspend fun disconnect() {
        val old = connection ?: return
        connection = null
        withContext(NonCancellable + Dispatchers.IO) { old.close() }
    }

    private suspend fun session(target: SftpDestination, secret: String, key: ByteArray? = privateKey): SftpConnection {
        check(remote == null)
        connection?.takeIf {
            target == catalog.value.destination && secret == password && key === privateKey && it.connected
        }?.let { return it }
        disconnect()
        return withContext(Dispatchers.IO) {
            // Retain ownership even if cancellation races the return to Main.
            val state = cache ?: CatalogCache(catalog.value.libraryId).also { cache = it }
            target.client(secret, key).open(state).also { connection = it }
        }
    }

    private fun scheduleDisconnect() {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            idle = coroutineContext.job
            try {
                delay(60_000)
            } finally {
                // A new task takes ownership when it cancels the timer.
                if (idle === coroutineContext.job) {
                    idle = null
                    disconnect()
                }
            }
        }
    }

    private fun runTask(block: suspend () -> Unit) {
        if (busy) return
        failure = null
        busy = true
        val timer = idle
        idle = null
        timer?.cancel()
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var success = false
            try {
                loaded.await()
                block()
                while (importsPending && connected) {
                    importsPending = false
                    uploadNew()
                }
                success = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: SetupFailure) {
                message = e.reason
            } catch (e: LibraryConflict) {
                failure = e
                message = "Verification failed. Your original file was kept. Check both copies before retrying."
            } catch (e: UntrustedServer) {
                message = "The server key changed. Verify the server before reconnecting."
            } catch (e: Exception) {
                failure = e
                message = "SFTP failed. Check the connection, password, folder and permissions, then retry."
            } finally {
                progress.clear()
                if (!success || !isActive) disconnect()
                if (connection != null) scheduleDisconnect()
                busy = false
            }
        }
    }

    fun forget() = runTask {
        save(SftpCatalog())
        disconnect()
        cache = null
        password = null
        privateKey?.fill(0)
        privateKey = null
        connected = false
        cancelRequest()
    }

    fun cancelRequest() {
        remote?.cancel()
        pending = emptyList()
        openAfter = false
        setup = false
    }

    fun approveRemote(proposal: Proposal, acknowledged: Boolean) = runTask {
        val manager = checkNotNull(remote)
        manager.approve(proposal, acknowledged)
        connected = manager.provider != null
        if (connected) client?.refresh()
        message = when {
            proposal.action == Approval.UNINSTALL -> "Helper removed. Library kept."
            manager.provider?.readOnly == true -> "Connected read-only"
            else -> "Cloud Library connected"
        }
        cancelRequest()
    }

    fun forgetRemote() = runTask { checkNotNull(remote).forget(); connected = false; client?.forget() }

    fun connect(target: SftpDestination, secret: String, key: ByteArray? = null,
                mode: Mode = Mode.SFTP, id: String = "", removal: ArtifactRecord? = null,
                challenge: (String) -> Unit) = runTask {
        if (remote != null) {
            try {
                remote.prepare(target.client(secret, key), mode, id, removal)
            } catch (e: UntrustedServer) {
                if (target.fingerprint != null) throw e
                challenge(e.fingerprint)
            }
            return@runTask
        }
        val old = catalog.value
        require(old.destination.fingerprint == null || target == old.destination)
        val list = try {
            session(target, secret, key).catalog()
        } catch (e: UntrustedServer) {
            if (target.fingerprint != null) throw e
            challenge(e.fingerprint)
            return@runTask
        }
        require(target.fingerprint != null)
        updateCatalog(target, list)
        if (key !== privateKey) {
            privateKey?.fill(0)
            privateKey = key?.copyOf()
        }
        password = secret
        connected = true
        setup = false
        if (pending.isEmpty()) uploadNew()
    }

    private suspend fun updateCatalog(target: SftpDestination, list: List<RemoteBook>) {
        val server = checkNotNull(connection)
        val old = catalog.value
        val next = withContext(Dispatchers.Default) {
            val keys = server.rowKeys()
            old.copy(destination = target, books = list.associateBy { keys[it.id] ?: it.id },
                libraryId = server.libraryId, legacy = server.legacy).takeUnless { it == old }
        }
        if (next != null) save(next)
    }

    fun migrate() = runTask {
        val target = catalog.value.destination
        val server = session(target, checkNotNull(password))
        server.migrate(context.cacheDir)
        updateCatalog(target, server.catalog())
    }

    fun refresh() {
        client?.let { it.refresh(); return }
        val secret = password
        if (secret == null) setup = true else connect(catalog.value.destination, secret, privateKey) {}
    }

    internal var usedArchive = false
        private set

    fun bulkDownload(mode: BulkDownload) = runTask {
        save(catalog.value.copy(bulkDownload = mode))
    }

    fun autoUpload(enabled: Boolean) = runTask {
        save(catalog.value.copy(autoSince = if (enabled) System.currentTimeMillis() else null))
    }

    fun added(ids: List<String> = emptyList()) {
        client?.let { it.added(ids); return }
        scope.launch {
            if (connected && catalog.value.autoSince != null) {
                if (busy) importsPending = true else runTask { uploadNew() }
            }
        }
    }

    private suspend fun uploadNew() {
        val since = catalog.value.autoSince ?: return
        val new = store.getAllFilesForSync().filter {
            !it.isDeleted && it.isAvailable && it.sourceFolderUri == null && !it.isOpdsStream() &&
                it.dateAddedTimestamp > since && it.bookId !in catalog.value.verified &&
                it.bookId !in catalog.value.books && it.uriString != null && it.type in ANDROID_READABLE_FILE_TYPES
        }
        if (new.isNotEmpty()) transfer(new, false)
    }

    fun request(books: List<RecentFileItem>, read: Boolean = false) {
        client?.let { it.request(books, read); return }
        if (books.isEmpty()) return
        if (busy) {
            if (books.any { it.bookId !in progress }) message = "Another transfer is running. Try again when it finishes."
            return
        }
        if (books.any { !it.isAvailable && it.bookId !in catalog.value.books || it.isOpdsStream() }) {
            message = "This book belongs to another source. Reconnect that source to download it."
            return
        }
        if (!connected) {
            pending = books
            openAfter = read
            setup = true
            return
        }
        cancelRequest()
        runTask { transfer(books, read) }
    }

    fun downloadOnOpen(item: RecentFileItem): Boolean {
        if (item.isAvailable || item.bookId !in catalog.value.books) return false
        request(listOf(item), read = true)
        return true
    }

    fun confirm() = request(pending, openAfter)

    fun canRemove(items: List<RecentFileItem>): Boolean {
        val state = catalog.value
        return !state.legacy && state.libraryId != null && items.isNotEmpty() && items.all { item ->
            val book = state.books[item.bookId]
            book != null && !item.isOpdsStream() && item.sourceFolderUri == null &&
                (!item.isAvailable || (item.getUri()?.scheme == "file" && state.verified[item.bookId] == book.id))
        }
    }

    fun remove(items: List<RecentFileItem>, permanent: Boolean) {
        client?.let { it.remove(items, permanent); return }
        if (busy || !canRemove(items)) return
        if (!connected) {
            setup = true
            return
        }
        val state = catalog.value
        runTask {
            val server = session(state.destination, checkNotNull(password))
            val revisions = server.revisions().filter { it.book != null }.associateBy { it.book!!.id }
            val keys = server.rowKeys()
            // Preflight the entire selection. Never unlink a provider URI or a linked folder original.
            val plans = items.distinctBy { it.bookId }.map { item ->
                val id = item.bookId
                val book = state.books.getValue(id)
                val revision = revisions[book.id] ?: throw LibraryConflict()
                if (revision.book != book || revision.library != state.libraryId || (keys[book.id] ?: book.id) != id) throw LibraryConflict()
                val local = store.getFileByBookId(id)
                if (local?.uriString != item.uriString || local?.isDeleted == true ||
                    local?.sourceFolderUri != null || item.isAvailable != (local?.isAvailable == true)) throw LibraryConflict()
                val file = if (item.isAvailable) withContext(Dispatchers.IO) {
                    val path = java.io.File(requireNotNull(item.getUri()?.path))
                    val dir = java.io.File(context.filesDir, "books")
                    if (path.parentFile != dir || path.canonicalFile != java.io.File(dir.canonicalFile, path.name) ||
                        !path.isFile || path.length() != book.size) throw LibraryConflict()
                    val digest = MessageDigest.getInstance("SHA-256")
                    path.inputStream().use { input ->
                        val buffer = ByteArray(65536)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            digest.update(buffer, 0, n)
                        }
                    }
                    if (digest.digest().hexDigest() != book.id) throw LibraryConflict()
                    path
                } else null
                if (!permanent) {
                    requireNotNull(file)
                    server.verifyCopy(book)
                }
                Triple(item, file, revision)
            }
            for ((item, file, revision) in plans) {
                val id = item.bookId
                if (permanent) server.deletePermanently(revision)
                withContext(NonCancellable) {
                    if (file != null) {
                        val uri = requireNotNull(item.uriString)
                        if (!store.detachDownload(id, uri)) throw LibraryConflict()
                        if (!withContext(Dispatchers.IO) { file.delete() }) {
                            store.restoreDownload(id, uri)
                            throw IOException("Could not remove device copy")
                        }
                    }
                    if (permanent) store.deleteFilePermanently(listOf(id))
                    val latest = catalog.value
                    save(latest.copy(verified = latest.verified - id,
                        books = if (permanent) latest.books - id else latest.books))
                }
            }
        }
    }

    private suspend fun transfer(books: List<RecentFileItem>, read: Boolean) {
        val server = session(catalog.value.destination, checkNotNull(password))
        val items = books.distinctBy { it.bookId }
        val commits = Mutex()
        val pendingDownloads = mutableListOf<RecentFileItem>()
        // Called under commits, or after all workers have stopped. Keep partial successes on failure.
        suspend fun flushDownloads() {
            if (pendingDownloads.isEmpty()) return
            val batch = pendingDownloads.toList()
            pendingDownloads.clear()
            val inserted = try {
                val fresh = store.insertDownloads(batch)
                val restored = batch.filter { row ->
                    row.bookId !in fresh && store.restoreDownload(row.bookId, requireNotNull(row.uriString))
                }
                fresh + restored.map { it.bookId }
            } catch (e: Exception) {
                for (row in batch) {
                    if (store.getFileByBookId(row.bookId)?.uriString != row.uriString) {
                        java.io.File(requireNotNull(row.getUri()?.path)).delete()
                    }
                }
                throw e
            }
            for (row in batch) {
                if (row.bookId !in inserted) java.io.File(requireNotNull(row.getUri()?.path)).delete()
            }
            if (inserted.isNotEmpty()) {
                val latest = catalog.value
                save(latest.copy(verified = latest.verified + inserted.associateWith { latest.books.getValue(it).id }))
                inserted.forEach { progress.remove(it) }
            }
            check(inserted.size == batch.size) { "A local book already exists" }
        }

        suspend fun process(library: RemoteLibrary, item: RecentFileItem) {
            val id = item.bookId
            progress[id] = 0f
            val current = catalog.value
            val job = currentCoroutineContext().job
            val onProgress = { count: Long, total: Long ->
                job.ensureActive()
                progress[id] = count.toFloat() / total
            }
            val remote = if (item.isAvailable) {
                val uri = requireNotNull(item.getUri())
                require(uri.scheme == "file" || uri.scheme == "content")
                fun input() = context.contentResolver.openInputStream(uri) ?: throw IOException()
                val hash = MessageDigest.getInstance("SHA-256")
                var size = 0L
                input().use { stream ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        job.ensureActive()
                        val n = stream.read(buffer)
                        if (n < 0) break
                        hash.update(buffer, 0, n)
                        size += n
                    }
                }
                val book = RemoteBook(hash.digest().hexDigest(), item.displayName.substringAfterLast('/'),
                    item.title, item.author, item.type.name, size)
                input().use { stream -> library.upload(book, stream) { onProgress(it, size) } }
                book
            } else {
                val book = current.books.getValue(id)
                val file = BookImporter(context).createBookFile(UUID.randomUUID().toString() + "." + item.type.name.lowercase())
                library.download(book, file) { onProgress(it, book.size) }
                val local = item.copy(uriString = file.toUri().toString(), isAvailable = true,
                    dateAddedTimestamp = System.currentTimeMillis(), fileContentModifiedTimestamp = file.lastModified())
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    commits.withLock {
                        pendingDownloads.add(local)
                        if (read || pendingDownloads.size >= DOWNLOAD_BATCH_SIZE) flushDownloads()
                    }
                    if (read) open(local)
                }
                return
            }
            // Merge against the latest committed catalog, even if a sibling transfer fails.
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                commits.withLock {
                    val latest = catalog.value
                    val rowKey = server.rowKeys()[remote.id] ?: remote.id
                    save(latest.copy(libraryId = server.libraryId, legacy = server.legacy, books = latest.books + (rowKey to remote),
                        verified = latest.verified + (id to remote.id)))
                }
                progress.remove(id)
            }
            if (read) withContext(Dispatchers.Main.immediate) {
                store.getFileByBookId(id)?.let(open)
            }
        }
        val downloads = items.none { it.isAvailable }
        val state = catalog.value
        try {
            usedArchive = if (downloads && items.size > 1 && state.bulkDownload != BulkDownload.SFTP) {
                server.downloadBatch(items, items.map { state.books.getValue(it.bookId) }, state.bulkDownload, ::process)
            } else {
                server.transfer(items, downloads, ::process)
                false
            }
        } finally {
            withContext(NonCancellable) { flushDownloads() }
        }
    }
}

internal const val DOWNLOAD_BATCH_SIZE = 32
