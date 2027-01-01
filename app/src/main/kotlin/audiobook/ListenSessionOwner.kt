package io.github.fpqc.doxa.audiobook

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Keep the playing source available until the replacement chapter and its checkpoint are ready. */
internal class ListenSessionOwner<R : Any>(private val createRepository: () -> R) {
    class Session<R>(
        val repository: R,
        val book: ListeningBook,
        var progress: BookTtsListeningProgressEntity,
    )

    var active: Session<R>? = null
        private set

    fun repositoryFor(bookId: String): R =
        active?.takeIf { it.book.bookId == bookId }?.repository ?: createRepository()

    suspend fun commit(
        repository: R,
        book: ListeningBook,
        progress: BookTtsListeningProgressEntity,
        save: suspend (BookTtsListeningProgressEntity) -> Unit,
    ) {
        require(book.bookId == progress.bookId)
        currentCoroutineContext().ensureActive()
        save(progress)
        // A database write can complete while a later selection cancels this transition.
        currentCoroutineContext().ensureActive()
        active = Session(repository, book, progress)
    }
}
