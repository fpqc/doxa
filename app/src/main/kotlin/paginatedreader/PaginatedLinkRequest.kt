package io.github.fpqc.doxa.paginatedreader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A page number is valid only for the paginator that resolved it. Start and dispose on the UI thread. */
internal class PaginatedLinkRequest(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private var disposed = false
    private var pending by mutableStateOf<Job?>(null)
    val resolving get() = pending != null

    fun <Target> start(
        readFootnote: () -> String?,
        resolvePage: suspend () -> Target?,
        showFootnote: (String) -> Unit,
        navigate: suspend (Target?) -> Unit,
    ) {
        if (disposed || !scope.isActive) return
        val previous = pending
        // Publish ownership before a cached result can complete synchronously.
        val request = scope.launch(start = CoroutineStart.LAZY) {
            val self = coroutineContext.job
            try {
                val (html, page) = withContext(io) {
                    val note = readFootnote()?.takeIf { it.isNotBlank() }
                    ensureActive()
                    note to if (note == null) resolvePage() else null
                }
                if (pending !== self || !isActive) return@launch
                if (html != null) showFootnote(html) else navigate(page)
            } finally {
                if (pending === self) pending = null
            }
        }
        pending = request
        previous?.cancel()
        request.start()
    }

    fun dispose() {
        disposed = true
        cancel()
    }

    fun cancel() {
        val old = pending
        pending = null
        old?.cancel()
    }
}
