package io.github.fpqc.doxa.audiobook

import io.github.fpqc.doxa.shared.SharedListenMediaOverlayInfo
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One parsed source per owner. The playback service keeps its own source across sheet changes. */
internal class ListenSourceCache<T : Any> {
    private val lock = Mutex()
    private var loaded: Pair<String, T>? = null

    suspend fun source(bookId: String, parse: suspend (String) -> T): T = lock.withLock {
        loaded?.takeIf { it.first == bookId }?.let { return it.second }
        val source = parse(bookId)
        currentCoroutineContext().ensureActive()
        loaded = bookId to source
        source
    }
}

internal data class PreparedListenBook(
    val book: ListeningBook,
    val progress: BookTtsListeningProgressEntity?,
    val archive: File?,
) {
    val overlay = if (archive != null) book.mediaOverlay else SharedListenMediaOverlayInfo()
}

/** Main-thread selection shared by both Listen sheet entry points. Never owns playing audio. */
internal class ListenPreparation(
    private val loadBook: suspend (String) -> ListeningBook,
    private val loadProgress: suspend (String) -> BookTtsListeningProgressEntity?,
    private val readableArchive: suspend (String) -> File?,
) {
    private var pending: Job? = null

    fun open(
        scope: CoroutineScope,
        bookId: String,
        onError: (Throwable) -> Unit,
        onReady: (PreparedListenBook) -> Unit,
    ): Job {
        pending?.cancel()
        return scope.launch {
            val prepared = try {
                val book = loadBook(bookId)
                ensureActive()
                val progress = loadProgress(bookId)
                val archive = if (book.mediaOverlay.hasNarration) readableArchive(bookId) else null
                PreparedListenBook(book, progress, archive)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                ensureActive()
                onError(failure)
                return@launch
            }
            // Some parsers and archive probes can finish even after cancellation.
            ensureActive()
            onReady(prepared)
        }.also { pending = it }
    }
}
