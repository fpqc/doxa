package io.github.fpqc.doxa.tts

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet

/** Identifies the reader operation that requested asynchronous text or audio. */
internal object ReaderSpeechRequests {
    private val sequence = MutableStateFlow(0L)
    val generation = sequence.asStateFlow()
    fun next(): Long = sequence.updateAndGet { it + 1 }
    fun stop(reader: VisibleReader?) {
        invalidate()
        reader?.stop()
    }

    fun invalidate() { next() }
    fun current(): Long = sequence.value
    fun valid(request: Long): Boolean = current() == request

    // Screen and session callbacks run on the main looper. The service can outlive the screen.
    interface VisibleReader {
        val bookId: String
        val suppressPlayback: Boolean
        fun interruption(active: Boolean)
        fun externalPlay(): Boolean
        fun pause()
        fun ready(request: Long)
        fun stop()
    }

    var interruptedBook: String? = null
    var visible: VisibleReader? = null
    fun sessionStarting(bookId: String?, source: String?, tagged: Boolean) {
        val bound = visible ?: return
        if (source == "READER" && bound.bookId == bookId) return
        // A tagged start already replaced the old operation when the reader issued it.
        if (!tagged) invalidate()
        bound.stop()
    }

    fun reader(bookId: String?, source: String?) =
        visible?.takeIf { source == "READER" && it.bookId == bookId }
}
