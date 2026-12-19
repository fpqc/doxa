package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.data.projectSourcePages
import io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferences
import io.github.fpqc.doxa.tts.SpeechDispatch
import io.github.fpqc.doxa.tts.StartingSpeech
import io.github.fpqc.doxa.withTtsReplacements
import kotlinx.coroutines.*

/** Use the same source, page binding and utterance grouping as the full stream.
 * A failed binding falls back to normal preparation, never to raw HTML. */
internal suspend fun BookPaginator.speechWindow(
    index: Int, page: Int?, cfi: String?, offset: Int, whole: Boolean,
    current: () -> Boolean
): EpubSpeechStart? = withContext(Dispatchers.IO) {
    val layout = layoutSources ?: return@withContext null
    val pages = ensureChapterPaginated(index) ?: return@withContext null
    if (!current()) return@withContext null
    val source = layout.source(index) ?: return@withContext null
    val map = projectSourcePages(source, pages) ?: return@withContext null
    val stream = BookUtterances.window(source, map, layout.speechToc(index))
    if (!current()) return@withContext null
    if (cfi != null) return@withContext stream.atPassage(index, cfi.substringBefore(':'), offset, whole)
    val first = chapterStartPageIndices[index] ?: return@withContext null
    val parts = map.pages.getOrNull((page ?: return@withContext null) - first) ?: return@withContext null
    parts.firstNotNullOfOrNull { stream.atVisible(index, it.sentenceId, it.visibleStart) }
}

internal suspend fun EpubSpeechStart.extendInBackground(
    scope: CoroutineScope, layout: Any, count: Int, preferences: ReaderTtsReplacementPreferences,
    book: String, assemble: suspend () -> BookUtterances?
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
    return copy(chunks = StartingSpeech(local, layout, signal, count))
}
