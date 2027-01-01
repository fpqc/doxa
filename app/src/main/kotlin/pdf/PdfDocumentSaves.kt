package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One mounted document. Lifecycle saves read the last page from this mount only. */
internal class PdfDocumentSaves(
    private val scope: CoroutineScope,
    private val latest: State<PdfReaderSaveSnapshot>,
    val persistence: PdfReaderPersistence,
) {
    private val pageEdits = Mutex()
    private val pendingMutations = mutableIntStateOf(0)
    val pageMutationActive: Boolean get() = pendingMutations.intValue > 0

    // Main-thread UI requests. Preserve repeated page edits in order, but never replay
    // a conversion against indices changed by an insert or delete.
    fun launchPageEdit(uiScope: CoroutineScope, isCurrent: () -> Boolean, action: suspend () -> Unit): Job =
        uiScope.launch {
            pendingMutations.intValue++
            try {
                pageEdits.withLock { if (isCurrent()) action() }
            } finally {
                pendingMutations.intValue--
            }
        }

    fun launchPageMutation(uiScope: CoroutineScope, action: suspend () -> Unit): Job = uiScope.launch {
        if (pageMutationActive) return@launch
        pendingMutations.intValue++
        try {
            pageEdits.withLock { action() }
        } finally {
            pendingMutations.intValue--
        }
    }

    fun save(force: Boolean): Job {
        val snapshot = latest.value
        return scope.launch { persistence.save(snapshot, force) }
    }

    fun persistInk(
        annotations: Map<Int, List<PdfAnnotation>>,
        deleted: Collection<PdfAnnotation>,
        reason: String,
    ): Job {
        val snapshot = latest.value
        return scope.launch {
            persistence.persistInk(snapshot.bookId, snapshot.annotationSession, annotations, deleted, reason)
        }
    }

    fun flushIfSettled(): Job? {
        val snapshot = latest.value
        return if (snapshot.initialRestorationComplete || snapshot.currentPage != 0) flush() else null
    }

    fun flush(): Job = scope.launch {
        persistence.save(latest.value, true)
    }
}
