package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.paginatedreader.data.SourcePageMap
import io.github.fpqc.doxa.paginatedreader.data.projectSourcePages
import io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferences
import io.github.fpqc.doxa.tts.SpeechDispatch
import io.github.fpqc.doxa.tts.StartingSpeech
import io.github.fpqc.doxa.withTtsReplacements
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import io.github.fpqc.doxa.tts.SpeechNeighbour

private suspend fun BookPaginator.bindSpeech(
    index: Int, byParagraph: Boolean, filterNotes: Boolean, current: () -> Boolean
): Pair<BookUtterances, SourcePageMap>? {
    val layout = layoutSources ?: return null
    val pages = ensureSpineItemPaginated(index) ?: return null
    if (!current()) return null
    val source = layout.source(index) ?: return null
    val map = projectSourcePages(source, pages) ?: return null
    if (!current()) return null
    return BookUtterances.window(source, map, layout.speechToc(index), byParagraph, filterNotes) to map
}

/** Use the same source, page binding and utterance grouping as the full stream.
 * A failed binding falls back to normal preparation, never to raw HTML. */
internal suspend fun BookPaginator.speechWindow(
    index: Int, page: Int?, cfi: String?, offset: Int, whole: Boolean, byParagraph: Boolean, filterNotes: Boolean,
    current: () -> Boolean
): EpubSpeechStart? = withContext(Dispatchers.IO) {
    val (stream, map) = bindSpeech(index, byParagraph, filterNotes, current) ?: return@withContext null
    if (!current()) return@withContext null
    if (cfi != null) return@withContext stream.atPassage(index, cfi.substringBefore(':'), offset, whole)
    val first = chapterStartPageIndices[index] ?: return@withContext null
    val parts = map.pages.getOrNull((page ?: return@withContext null) - first) ?: return@withContext null
    parts.firstNotNullOfOrNull { stream.atVisible(index, it.sentenceId, it.visibleStart) }
}

internal suspend fun EpubSpeechStart.extendInBackground(
    scope: CoroutineScope, layout: Any, count: Int, preferences: ReaderTtsReplacementPreferences,
    book: String, paginator: BookPaginator, byParagraph: Boolean, filterNotes: Boolean, assemble: suspend () -> BookUtterances?
): EpubSpeechStart {
    val local = withContext(Dispatchers.Default) { chunks.withTtsReplacements(preferences, book) }
    val signal = CompletableDeferred<SpeechDispatch.Update?>()
    scope.launch {
        try {
            val stream = assemble() ?: return@launch
            val full = withContext(Dispatchers.Default) { stream.units.withTtsReplacements(preferences, book) }
            signal.complete(SpeechDispatch.Update(full, preferences))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            timber.log.Timber.w(failure, "Cannot extend reader speech")
        }
    }.invokeOnCompletion { signal.complete(null) }
    val requests = Channel<SpeechNeighbour>(capacity = 1)
    signal.invokeOnCompletion { requests.close() }
    scope.launch(Dispatchers.IO) {
        for (request in requests) {
            if (signal.isCompleted) break
            try {
                val units = paginator.neighbour(request, count, byParagraph, filterNotes) { isActive && !signal.isCompleted }
                if (units != null) {
                    val ready = units.withTtsReplacements(preferences, book)
                    val next = StartingSpeech(ready, layout, signal, count, requests)
                    request.reply.complete(SpeechDispatch.Update(next, preferences))
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                timber.log.Timber.w(failure, "Cannot prepare adjacent speech")
            } finally {
                request.reply.complete(null)
            }
        }
    }
    return copy(chunks = StartingSpeech(local, layout, signal, count, requests))
}

// Demand wins over the sequential book scan. A verified empty binding may be
// crossed in either direction. Any unavailable binding requires the full map.
private suspend fun BookPaginator.neighbour(
    request: SpeechNeighbour, count: Int, byParagraph: Boolean, filterNotes: Boolean, current: () -> Boolean
): List<TtsChunk>? = adjacentSpeech(request, count, current) { bindSpeech(it, byParagraph, filterNotes, current)?.first?.units }

internal suspend fun adjacentSpeech(
    request: SpeechNeighbour, count: Int, current: () -> Boolean, load: suspend (Int) -> List<TtsChunk>?
): List<TtsChunk>? {
    require(request.direction == 1 || request.direction == -1)
    var index = request.source + request.direction
    while (index in 0 until count && current()) {
        val units = load(index) ?: return null
        if (units.isNotEmpty()) return units.takeIf { current() }
        index += request.direction
    }
    return null
}
