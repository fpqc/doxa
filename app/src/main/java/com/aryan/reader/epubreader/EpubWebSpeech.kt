package com.aryan.reader.epubreader

import androidx.compose.runtime.snapshotFlow
import com.aryan.reader.paginatedreader.TtsChunk
import com.aryan.reader.tts.ReaderSpeechRequests
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import org.json.JSONArray

private fun speechChunkDescriptors(chunks: List<TtsChunk>): String {
    val descriptors = JSONArray()
    chunks.forEach { descriptors.put(JSONArray().put(it.sourceCfi).put(it.startOffsetInSource).put(it.text)) }
    return descriptors.toString()
}

/**
 * Query only the document that finished its initial scroll. A replacement request must
 * release the wait even if that document never arrives. JavaScript replies arrive later
 * on the main looper and must still belong to this request and view.
 */
internal suspend fun requestWebSpeechChunk(
    chapter: Int,
    request: Long,
    chunks: List<TtsChunk>,
    currentView: () -> InteractiveWebView?,
    onResult: (Int?) -> Unit,
) {
    if (chunks.isEmpty()) return onResult(null)
    val document = snapshotFlow { currentView()?.takeIf { it.speechDocumentChapter == chapter } }
    val (view, generation) = combine(document, ReaderSpeechRequests.generation) { candidate, epoch ->
        candidate to epoch
    }.first { (candidate, epoch) -> candidate != null || epoch != request }
    if (generation != request || view == null) return onResult(null)

    val descriptors = speechChunkDescriptors(chunks)
    view.evaluateJavascript("window.readerSpeechChunkAt?.(null, null, $descriptors)") { result ->
        onResult(result?.toIntOrNull()?.takeIf {
            it in chunks.indices && ReaderSpeechRequests.valid(request) && view === currentView()
        })
    }
}

/** Gesture order belongs to this document binding, independently of the service request ID. */
internal suspend fun InteractiveWebView.trackSpeechGestures(
    chunks: List<TtsChunk>,
    accept: (held: Boolean) -> Boolean,
    onTarget: (index: Int, held: Boolean, isCurrent: () -> Boolean) -> Unit,
) {
    if (chunks.isEmpty()) return
    var generation = 0
    try {
        setSpeechSync(speechChunkDescriptors(chunks)) { index, held ->
            if (index in chunks.indices && accept(held)) {
                val request = ++generation
                onTarget(index, held) { request == generation }
            }
        }
        awaitCancellation()
    } finally {
        generation++
        setSpeechSync(null, null)
    }
}
