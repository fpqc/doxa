package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.data.IndexedBook
import io.github.fpqc.doxa.rememberParagraphSpeech
import io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferences
import io.github.fpqc.doxa.tts.ReaderSpeechRequests
import io.github.fpqc.doxa.withTtsReplacements
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import androidx.compose.runtime.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive

// A new turn supersedes the start request, but still needs the same verified layout.
// Leaving the layout cancels its work. A failed build is retryable.
internal class SpeechPreparation<T : Any>(private val scope: CoroutineScope, private val build: suspend () -> T?) {
    private var task: kotlinx.coroutines.Deferred<T?>? = null

    @Synchronized
    private fun shared() = task ?: scope.async {
        try {
            build()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            timber.log.Timber.w(failure, "Unable to prepare native speech")
            null
        }
    }.also { task = it }

    val ready get() = synchronized(this) { task?.isCompleted == true }

    suspend fun await(current: () -> Boolean): T? {
        if (!current()) return null
        val work = shared()
        val result = work.await()
        if (result == null) synchronized(this) { if (task === work) task = null }
        return result?.takeIf { current() }
    }
}

@Composable
internal fun rememberSpeechBook(paginator: BookPaginator?): ReaderSpeechBook? = key(paginator) {
    val layoutScope = rememberCoroutineScope()
    // Keep the verified source and its sentence index across grouping changes.
    val source = remember(paginator) { SpeechPreparation(layoutScope) { paginator?.prepareSourceBook() } }
    val byParagraph = rememberParagraphSpeech()
    val filterNotes = io.github.fpqc.doxa.rememberSmartSuperscripts()
    key(byParagraph, filterNotes) {
        val scope = rememberCoroutineScope()
        remember { paginator?.let { ReaderSpeechBook(it, scope, source, byParagraph, filterNotes) } }
    }
}

internal class ReaderSpeechBook(
    private val paginator: BookPaginator,
    private val scope: CoroutineScope,
    source: SpeechPreparation<IndexedBook>,
    private val byParagraph: Boolean,
    private val filterNotes: Boolean,
) {
    private val assembly = SpeechPreparation(scope) {
        val book = source.await { scope.isActive } ?: return@SpeechPreparation null
        val units = BookUtterances.assemble(book, byParagraph, filterNotes) { scope.isActive } ?: return@SpeechPreparation null
        BookSpeech(book) to units
    }

    private suspend fun prepare(current: () -> Boolean) = assembly.await(current)

    val identity = Any()

    suspend fun project(current: () -> Boolean) = prepare(current)?.second?.units

    suspend fun visible(lines: List<io.github.fpqc.doxa.paginatedreader.NativeSpeechLine>): io.github.fpqc.doxa.paginatedreader.TtsChunk? {
        val request = ReaderSpeechRequests.current()
        val current = { ReaderSpeechRequests.valid(request) }
        val (speech, stream) = prepare(current) ?: return null
        return withContext(Dispatchers.Default) {
            val first = speech.onLines(lines, current) as? SpeechRead.Sentence ?: return@withContext null
            val entry = stream.atPage(first) ?: return@withContext null
            stream.units[entry.index].takeIf { current() }
        }
    }

    suspend fun start(
        request: Long, source: Int, page: Int?, cfi: String?, offset: Int, whole: Boolean,
        preferences: ReaderTtsReplacementPreferences, bookId: String, local: Boolean
    ): EpubSpeechStart? {
        val current = { ReaderSpeechRequests.valid(request) }
        if (!current()) return null
        val documents = paginator.layoutSources?.documents
        if (local && !assembly.ready && documents != null) {
            val window = try {
                paginator.speechWindow(source, page, cfi, offset, whole, byParagraph, filterNotes, current)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                timber.log.Timber.w(failure, "Speech window unavailable")
                null
            }
            if (!current()) return null
            if (window != null) return window.extendInBackground(scope, identity, documents.size, preferences, bookId, paginator, byParagraph, filterNotes) {
                prepare { scope.isActive }?.second
            }.takeIf { current() }
        }
        val (speech, stream) = prepare(current) ?: return null
        val start = withContext(Dispatchers.Default) {
            if (!current()) return@withContext null
            val entry = if (cfi != null) {
                stream.atPassage(source, cfi.substringBefore(':'), offset, whole)
            } else {
                var target = page ?: return@withContext null
                var read = speech.onPage(target, current)
                while (read is SpeechRead.Silent && current()) read = speech.onPage(++target, current)
                stream.atPage(read as? SpeechRead.Sentence ?: return@withContext null)
            } ?: return@withContext null
            if (!current()) return@withContext null
            entry.copy(chunks = entry.chunks.withTtsReplacements(preferences, bookId))
        }
        return start?.takeIf { current() }
    }
}
