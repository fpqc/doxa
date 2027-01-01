package io.github.fpqc.doxa

import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.search.LibraryContentSearch
import io.github.fpqc.doxa.shared.MobileExternalFileCloseAction
import io.github.fpqc.doxa.shared.mobileExternalFileCloseAction
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

internal fun SharedPreferences.externalFileBehavior() = getString("external_file_behavior", "ASK") ?: "ASK"

/** Direct views never own a file. Only a new private import may enter the removal journal. */
internal class ExternalDocuments(
    private val scope: CoroutineScope,
    private val prefs: SharedPreferences,
    private val state: MutableStateFlow<ReaderScreenState>,
    private val store: AndroidBookStore,
    private val index: LibraryContentSearch,
    private val documents: ReaderDocuments,
) {
    private val finish = Channel<Unit>(Channel.BUFFERED)
    val finished = finish.receiveAsFlow()
    private var directId: String? = null
    private var imported: PendingExternalFileRemoval? = null
    private val cleanup = Mutex()
    private val publishing = ConcurrentHashMap<PendingExternalFileRemoval, Job>()

    fun temporary(): String = "temporary-${UUID.randomUUID()}".also { directId = it }

    fun imported(bookId: String, uri: String, publication: Job) {
        val copy = PendingExternalFileRemoval(bookId, uri)
        publishing[copy] = publication
        publication.invokeOnCompletion { publishing.remove(copy, publication) }
        imported = copy
        if (prefs.externalFileBehavior() == "DELETE") remember(copy)
    }

    /** True skips the ordinary metadata flush for ephemeral or discarded documents. */
    fun close(bookId: String?, uri: String?): Boolean {
        val temporary = bookId != null && directId == bookId
        documents.close(temporary)
        if (temporary) {
            directId = null
            scope.launch { finish.send(Unit) }
            return true
        }
        val copy = imported?.takeIf { it.bookId == bookId } ?: return false
        imported = null
        if (uri != null && uri != copy.uriString) {
            Timber.w("Preserving changed external document for $bookId")
            return false
        }
        val behavior = prefs.externalFileBehavior()
        when (mobileExternalFileCloseAction(behavior)) {
            MobileExternalFileCloseAction.PROMPT -> {
                val request = ExternalCopyPrompt(copy)
                state.update { it.copy(externalCopyPrompt = request) }
            }
            MobileExternalFileCloseAction.DELETE -> {
                discard(copy, finishActivity = behavior == "TEMPORARY")
                return true
            }
            MobileExternalFileCloseAction.KEEP -> forget(copy)
        }
        return false
    }

    fun answer(request: ExternalCopyPrompt, keep: Boolean, dontAskAgain: Boolean) {
        val current = state.getAndUpdate { snapshot ->
            if (snapshot.externalCopyPrompt === request) snapshot.copy(externalCopyPrompt = null) else snapshot
        }
        if (current.externalCopyPrompt !== request) return
        val copy = request.copy
        if (dontAskAgain) setBehavior(if (keep) "KEEP" else "DELETE")
        if (keep) forget(copy) else discard(copy)
    }

    fun setBehavior(behavior: String) {
        prefs.edit { putString("external_file_behavior", behavior) }
        state.update { it.copy(externalFileBehavior = behavior) }
    }

    fun pending(): List<PendingExternalFileRemoval> =
        prefs.getStringSet(KEY, emptySet()).orEmpty().mapNotNull(::decodePendingExternalFileRemoval)
            .distinctBy { it.bookId }

    fun recover() {
        val entries = pending()
        if (entries.isEmpty()) return
        scope.launch {
            for (copy in entries) {
                if (retire(copy)) documents.forgetRemoved(copy.bookId)
            }
        }
    }

    suspend fun beforeReimport(bookId: String): Boolean {
        val copy = pending().firstOrNull { it.bookId == bookId } ?: return true
        retire(copy)
        // A retryable error leaves the journal entry live. Never reopen it as a kept book.
        return pending().none { it.bookId == bookId }
    }

    private fun discard(copy: PendingExternalFileRemoval, finishActivity: Boolean = false) {
        remember(copy)
        scope.launch {
            retire(copy)
            if (finishActivity) finish.send(Unit)
        }
    }

    private suspend fun retire(copy: PendingExternalFileRemoval): Boolean {
        // A PDF becomes readable before intake finishes. A missing row is safe for crash
        // recovery only after that writer can no longer publish a row for the discarded file.
        publishing[copy]?.join()
        return retirePublished(copy)
    }

    private suspend fun retirePublished(copy: PendingExternalFileRemoval): Boolean = cleanup.withLock {
        if (copy !in pending()) return@withLock false
        val removed = try {
            // ID-only legacy entries cannot distinguish a replacement with identical bytes.
            copy.uriString != null && store.retireExternalCopy(copy.bookId, copy.uriString)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            Timber.w(failure, "Will retry external copy cleanup for ${copy.bookId}")
            return@withLock false
        }
        if (removed) {
            try {
                index.remove(copy.bookId)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                Timber.w(failure, "Could not clear search index for ${copy.bookId}")
            }
        } else {
            Timber.w("Keeping external document ${copy.bookId}: missing or superseded private URI")
        }
        forget(copy)
        removed
    }

    // Main handles prompts and IO can finish an earlier removal during re-import.
    private fun remember(copy: PendingExternalFileRemoval) = synchronized(prefs) {
        write(pending().filterNot { it.bookId == copy.bookId } + copy)
    }

    private fun forget(copy: PendingExternalFileRemoval) = synchronized(prefs) {
        val entries = pending()
        if (copy in entries) write(entries - copy)
    }

    private fun write(entries: List<PendingExternalFileRemoval>) {
        prefs.edit(commit = true) {
            if (entries.isEmpty()) remove(KEY)
            else putStringSet(KEY, entries.mapTo(mutableSetOf(), ::encodePendingExternalFileRemoval))
        }
    }

    private companion object {
        const val KEY = "pending_external_file_removals"
    }
}

// A new close is a new decision, even for the same book and URI.
class ExternalCopyPrompt internal constructor(internal val copy: PendingExternalFileRemoval)
