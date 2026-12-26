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
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    val transfers = TransferDisplay(scope)

    val client = PrimaryLibrary(context, store, scope, this, remote, open)

    private fun runTask(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: SetupFailure) {
                message = e.reason
            } catch (e: UntrustedServer) {
                message = "The server key changed. Verify the server before reconnecting."
            } catch (e: Exception) {
                message = "SFTP failed. Check the connection, password, folder and permissions, then retry."
            } finally {
                busy = false
            }
        }
    }

    fun cancelRequest() {
        remote.cancelProposal()
        setup = false
    }

    fun approveRemote(proposal: Proposal, acknowledged: Boolean) = runTask {
        remote.approve(proposal, acknowledged)
        connected = remote.provider != null
        if (connected) client.refresh()
        message = when {
            proposal.action == Approval.UNINSTALL -> "Helper removed. Library kept."
            remote.provider?.readOnly == true -> "Connected read-only"
            else -> "Cloud Library connected"
        }
        cancelRequest()
    }

    fun forgetRemote() = runTask {
        remote.forget()
        connected = false
        client.forget()
    }

    fun connect(target: SftpDestination, secret: String, key: ByteArray? = null,
                mode: Mode = Mode.SFTP, id: String = "", removal: ArtifactRecord? = null,
                challenge: (String) -> Unit) = runTask {
        try {
            remote.prepare(target.client(secret, key), mode, id, removal)
        } catch (e: UntrustedServer) {
            if (target.fingerprint != null) throw e
            challenge(e.fingerprint)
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
