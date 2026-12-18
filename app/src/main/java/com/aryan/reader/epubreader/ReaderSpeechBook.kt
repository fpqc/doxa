package com.aryan.reader.epubreader

import com.aryan.reader.paginatedreader.BookPaginator
import com.aryan.reader.shared.ReaderTtsReplacementPreferences
import com.aryan.reader.tts.ReaderSpeechRequests
import com.aryan.reader.withTtsReplacements
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Prepared once per native layout. The service owns its active session independently. */
internal class ReaderSpeechBook(private val paginator: BookPaginator) {
    private var prepared: Pair<BookSpeech, BookUtterances>? = null

    suspend fun start(
        request: Long, source: Int, page: Int?, cfi: String?, offset: Int, whole: Boolean,
        preferences: ReaderTtsReplacementPreferences, bookId: String
    ): EpubSpeechStart? {
        val current = { ReaderSpeechRequests.valid(request) }
        if (!current()) return null
        val (speech, stream) = prepared ?: run {
            val book = paginator.prepareSourceBook() ?: return null
            val units = BookUtterances.assemble(book, current) ?: return null
            if (!current()) return null
            (BookSpeech(book) to units).also { prepared = it }
        }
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
