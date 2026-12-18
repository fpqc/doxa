package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferences
import io.github.fpqc.doxa.tts.ReaderSpeechRequests
import io.github.fpqc.doxa.withTtsReplacements
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Prepared once per native layout. The service owns its active session independently. */
internal class ReaderSpeechBook(private val paginator: BookPaginator) {
    private var prepared: Pair<BookSpeech, BookUtterances>? = null

    private suspend fun prepare(current: () -> Boolean): Pair<BookSpeech, BookUtterances>? {
        return prepared ?: run {
            val book = paginator.prepareSourceBook() ?: return null
            val units = BookUtterances.assemble(book, current) ?: return null
            if (!current()) return null
            (BookSpeech(book) to units).also { prepared = it }
        }
    }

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
        preferences: ReaderTtsReplacementPreferences, bookId: String
    ): EpubSpeechStart? {
        val current = { ReaderSpeechRequests.valid(request) }
        if (!current()) return null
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
