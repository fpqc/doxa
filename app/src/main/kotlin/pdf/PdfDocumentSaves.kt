package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.State
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One mounted document. Never look up the active tab after a rich-text flush suspends. */
internal class PdfDocumentSaves(
    private val scope: CoroutineScope,
    private val latest: State<PdfReaderSaveSnapshot>,
    val persistence: PdfReaderPersistence,
    private val richText: RichTextController?,
) {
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
        if (richText != null) withContext(NonCancellable) { richText.saveImmediate() }
        persistence.save(latest.value, true)
    }
}
