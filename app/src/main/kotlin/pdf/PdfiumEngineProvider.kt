package io.github.fpqc.doxa.pdf

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

internal object PdfiumEngineProvider {
    private val pdfiumMutex = Mutex()
    private val foregroundInteractions = MutableStateFlow(0)

    /**
     * Marks a coroutine that already owns [pdfiumMutex]. Nested PDFium work on
     * the same coroutine (for example one selection drag event mapping several
     * rects) must not queue behind itself. Do not launch concurrent children
     * inside a locked block: they inherit this marker.
     */
    private class PdfiumLockElement : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<PdfiumLockElement>
    }

    /**
     * Serialises access to PDFium. Re-entrant for the coroutine that already
     * holds the lock, so a multi-step selection operation can take the global
     * mutex once instead of once per primitive.
     */
    suspend fun <T> withPdfium(block: suspend () -> T): T {
        if (currentCoroutineContext()[PdfiumLockElement] != null) {
            return block()
        }
        return pdfiumMutex.withLock {
            withContext(PdfiumLockElement()) { block() }
        }
    }

    fun <T> withPdfiumBlocking(block: () -> T): T =
        runBlocking {
            pdfiumMutex.withLock { block() }
        }

    /**
     * Marks the start of user-facing work (selection drag, long-press selection).
     * Background document jobs wait for a turn instead of interleaving a page
     * extraction into every selection update. Callers must pair this with
     * [endForegroundInteraction] in a finally block.
     */
    fun beginForegroundInteraction() {
        foregroundInteractions.update { it + 1 }
    }

    fun endForegroundInteraction() {
        foregroundInteractions.update { it - 1 }
    }

    suspend fun <T> withPdfiumForegroundInteraction(block: suspend () -> T): T {
        beginForegroundInteraction()
        try {
            return block()
        } finally {
            endForegroundInteraction()
        }
    }

    /** Suspends while any foreground PDFium interaction is in flight. */
    suspend fun awaitBackgroundPdfiumTurn() {
        foregroundInteractions.first { it == 0 }
    }

    /**
     * Background PDFium work that yields to active reading interactions before
     * taking the global lock.
     */
    suspend fun <T> withPdfiumBackground(block: suspend () -> T): T {
        awaitBackgroundPdfiumTurn()
        return withPdfium(block)
    }
}
