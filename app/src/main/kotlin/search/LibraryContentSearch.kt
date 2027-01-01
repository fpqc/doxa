package io.github.fpqc.doxa.search

import android.content.Context
import io.github.fpqc.doxa.ReaderScreenState
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger

/** One session per ViewModel. Queries see the projected library, startup indexing sees the store. */
internal class LibraryContentSearch(
    private val context: Context,
    private val scope: CoroutineScope,
    private val bookStore: AndroidBookStore,
    private val state: MutableStateFlow<ReaderScreenState>,
) {
    private val session = GlobalSearchSession(context.filesDir)
    private val generation = AtomicInteger()
    private val reconciliation = Mutex()
    private var lastInventory: Map<String, String>? = null
    private val enabled get() = state.value.libraryState.searchInsideFiles

    fun setEnabled(value: Boolean): Boolean {
        if (value == enabled) return false
        generation.incrementAndGet()
        state.update {
            it.copy(libraryState = it.libraryState.copy(searchInsideFiles = value, contentSearchResults = emptyList()))
        }
        if (value) reconcile(force = true)
        return true
    }

    private fun RecentFileItem.entry() = GlobalSearchSession.Entry(
        bookId, GlobalSearchIndexer.contentHashFor(type, fileSize, fileContentModifiedTimestamp),
    )

    fun indexImport(item: RecentFileItem) {
        if (!enabled || !SharedGlobalSearchPolicy.isContentSearchable(item.type)) return
        scope.launch(Dispatchers.IO) {
            val entry = item.entry()
            if (!session.isFresh(entry) && enabled) {
                GlobalSearchIndexer.enqueue(context, item.bookId, item.uriString, item.type, item.displayName, entry.contentHash)
            }
        }
    }

    suspend fun remove(bookId: String) {
        GlobalSearchIndexer.cancel(context, bookId)
        reconciliation.withLock {
            lastInventory = null
            session.remove(bookId)
        }
    }

    // A progress write can reorder the library without changing any indexed content.
    fun reconcile(force: Boolean = false) {
        scope.launch(Dispatchers.IO) {
            reconciliation.withLock {
                if (!enabled) return@launch
                val items = bookStore.getRecentFilesFlow().first().filter {
                    SharedGlobalSearchPolicy.isContentSearchable(it.type)
                }
                val entries = items.map { it.entry() }
                val inventory = entries.associate { it.bookId to it.contentHash }
                if (!force && lastInventory == inventory) return@launch
                val byId = items.associateBy { it.bookId }
                val missing = session.syncLibrary(entries)
                if (!enabled) return@launch
                val requests = missing.map { entry ->
                    val item = byId.getValue(entry.bookId)
                    GlobalSearchIndexRequest(item.bookId, item.uriString, item.type, item.displayName, entry.contentHash)
                }
                GlobalSearchIndexer.enqueueBatch(context, requests)
                lastInventory = inventory
            }
        }
    }

    fun search(query: String, projected: StateFlow<ReaderScreenState>) {
        val ticket = generation.incrementAndGet()
        scope.launch(Dispatchers.IO) {
            val trimmed = query.trim()
            if (!enabled || ticket != generation.get()) return@launch
            val results = if (trimmed.isEmpty()) emptyList() else {
                session.query(projected.value.rawLibraryFiles.map { it.entry() }, trimmed)
            }
            state.update {
                if (ticket != generation.get() || !it.libraryState.searchInsideFiles) it
                else it.copy(libraryState = it.libraryState.copy(contentSearchResults = results))
            }
        }
    }
}
