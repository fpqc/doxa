package io.github.fpqc.doxa

import android.content.Context
import androidx.compose.runtime.*
import androidx.core.net.toUri
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.getUri
import io.github.fpqc.doxa.sync.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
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
    fun client(password: String) = SftpLibrary(host, port, user, folder, fingerprint, password)
}

@Serializable
internal data class SftpCatalog(
    val destination: SftpDestination = SftpDestination(),
    val books: Map<String, RemoteBook> = emptyMap(),
    val verified: Map<String, String> = emptyMap(),
    val autoSince: Long? = null,
) {
    fun syncedIds() = verified.filterValues { it in books }.keys
    fun merge(local: List<RecentFileItem>): List<RecentFileItem> {
        if (books.isEmpty()) return local
        val known = local.mapTo(mutableSetOf()) { it.bookId }
        val mapped = verified.filterKeys { it in known }.values.toSet()
        return local + books.values.mapNotNull {
            if (it.id in known || it.id in mapped) null else it.row()
        }
    }
}

private fun RemoteBook.row(): RecentFileItem? {
    val type = ANDROID_READABLE_FILE_TYPES.find { it.name == format } ?: return null
    return RecentFileItem(id, null, type, name, 0L, title = title, author = author,
        fileSize = size, isRecent = false, isAvailable = false)
}

internal fun AndroidBookStore.libraryBooks(sync: LibrarySftp?) =
    if (sync == null) getRecentFilesFlow() else kotlinx.coroutines.flow.combine(getRecentFilesFlow(), sync.catalog) { local, catalog ->
        withContext(Dispatchers.Default) { catalog.merge(local) }
    }

internal class LibrarySftp(
    private val context: Context,
    private val store: AndroidBookStore,
    private val scope: CoroutineScope,
    private val open: (RecentFileItem) -> Unit,
) {
    private val prefs = context.getSharedPreferences("sftp_library_v1", Context.MODE_PRIVATE)
    val catalog = MutableStateFlow(SftpCatalog())
    private var password: String? = null
    var connected by mutableStateOf(false)
        private set
    var setup by mutableStateOf(false)
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    val progress = mutableStateMapOf<String, Float>()
    var pending by mutableStateOf<List<RecentFileItem>>(emptyList())
        private set
    private var openAfter = false
    private var importsPending = false
    private val loaded = scope.async(Dispatchers.IO) {
        val saved = prefs.getString("catalog", null)
        if (saved != null) catalog.value = Json.decodeFromString<SftpCatalog>(saved)
    }

    private suspend fun save(value: SftpCatalog) {
        withContext(Dispatchers.IO) {
            check(prefs.edit().putString("catalog", Json.encodeToString(value)).commit())
        }
        catalog.value = value
    }

    private fun runTask(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                loaded.await()
                block()
                while (importsPending && connected) {
                    importsPending = false
                    uploadNew()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: LibraryConflict) {
                message = "Verification failed. Your original file was kept. Check both copies before retrying."
            } catch (e: UntrustedServer) {
                message = "The server key changed. Verify the server before reconnecting."
            } catch (e: Exception) {
                message = "SFTP failed. Check the connection, password, folder and permissions, then retry."
            } finally {
                progress.clear()
                busy = false
            }
        }
    }

    fun forget() = runTask {
        save(SftpCatalog())
        password = null
        connected = false
        cancelRequest()
    }

    fun cancelRequest() {
        pending = emptyList()
        openAfter = false
        setup = false
    }

    fun connect(target: SftpDestination, secret: String, challenge: (String) -> Unit) = runTask {
        val old = catalog.value
        require(old.destination.fingerprint == null || target == old.destination)
        val list = try {
            withContext(Dispatchers.IO) { target.client(secret).connect { it.catalog() } }
        } catch (e: UntrustedServer) {
            if (target.fingerprint != null) throw e
            challenge(e.fingerprint)
            return@runTask
        }
        require(target.fingerprint != null)
        save(old.copy(destination = target, books = list.associateBy { it.id }))
        password = secret
        connected = true
        setup = false
        if (pending.isEmpty()) uploadNew()
    }

    fun refresh() {
        val secret = password
        if (secret == null) setup = true else connect(catalog.value.destination, secret) {}
    }

    fun autoUpload(enabled: Boolean) = runTask {
        save(catalog.value.copy(autoSince = if (enabled) System.currentTimeMillis() else null))
    }

    fun added() {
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

    private suspend fun transfer(books: List<RecentFileItem>, read: Boolean) {
        val client = catalog.value.destination.client(checkNotNull(password))
        for (item in books.distinctBy { it.bookId }) {
            val id = item.bookId
            progress[id] = 0f
            val current = catalog.value
            val job = currentCoroutineContext().job
            val remote = withContext(Dispatchers.IO) {
                val onProgress = { count: Long, total: Long ->
                    job.ensureActive()
                    progress[id] = count.toFloat() / total
                }
                if (item.isAvailable) {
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
                    client.connect { library ->
                        input().use { stream -> library.upload(book, stream) { onProgress(it, size) } }
                    }
                    book
                } else {
                    val book = current.books.getValue(id)
                    val file = BookImporter(context).createBookFile(UUID.randomUUID().toString() + "." + item.type.name.lowercase())
                    check(store.getFileByBookId(id) == null)
                    client.connect { library -> library.download(book, file) { onProgress(it, book.size) } }
                    withContext(NonCancellable) {
                        val local = item.copy(uriString = file.toUri().toString(), isAvailable = true,
                            dateAddedTimestamp = System.currentTimeMillis(), fileContentModifiedTimestamp = file.lastModified())
                        try {
                            check(store.getFileByBookId(id) == null)
                            store.addRecentFile(local)
                        } finally {
                            if (store.getFileByBookId(id)?.uriString != local.uriString) file.delete()
                        }
                    }
                    book
                }
            }
            save(current.copy(books = current.books + (remote.id to remote), verified = current.verified + (id to remote.id)))
            progress.remove(id)
            if (read) store.getFileByBookId(id)?.let(open)
        }
    }
}
