package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.shared.SummarizationResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch

/** One result slot per document and operation. HTTP callbacks may run on IO after cancellation. */
internal class ReaderAiRequest {
    var result by mutableStateOf<SummarizationResult?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    private var pending: Job? = null
    private var chapter by mutableStateOf<Int?>(null)

    // Suppress the previous chapter immediately, before the sheet's entry effect runs.
    fun forChapter(index: Int): ReaderAiRequest? = takeIf { chapter == index }

    fun retainChapter(index: Int) {
        if (chapter != index) clear()
    }

    fun clear() {
        pending?.cancel()
        pending = null
        chapter = null
        result = null
        loading = false
    }

    fun start(
        scope: CoroutineScope,
        chapterIndex: Int,
        revealOnFirstChunk: Boolean = false,
        save: suspend (String) -> Unit = {},
        generate: suspend (emit: (SummarizationResult) -> Unit) -> Unit,
    ) {
        clear()
        chapter = chapterIndex
        loading = true
        pending = scope.launch {
            val text = StringBuilder()
            // Serialize deltas, errors and cache hits on the reader scope. A canceled collector
            // cannot publish into a replacement request even if the transport is still blocked.
            channelFlow<SummarizationResult> {
                generate { trySend(it) }
            }.buffer(Channel.UNLIMITED).collect { part ->
                currentCoroutineContext().ensureActive()
                if (result?.error != null) return@collect
                result = when {
                    part.error != null || part.isCacheHit -> part
                    else -> {
                        if (revealOnFirstChunk) loading = false
                        text.append(part.summary.orEmpty())
                        SummarizationResult(summary = text.toString())
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            loading = false
            if (result?.error == null && text.isNotBlank()) save(text.toString())
        }
    }
}
