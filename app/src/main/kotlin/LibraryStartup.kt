package io.github.fpqc.doxa

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** One cold collection on startup. Keep the gate only, never the inventory. */
internal class LibraryStartup {
    private val released = CompletableDeferred<Unit>()

    suspend fun awaitFirstInventory(inventory: Flow<*>) {
        try {
            withTimeoutOrNull(10_000) { inventory.first() }
        } catch (_: Exception) {
            // As before, a failed or empty stream cannot strand startup tasks.
        }
        currentCoroutineContext().ensureActive()
        released.complete(Unit)
    }

    suspend fun awaitDelay(delayMillis: Long) {
        released.await()
        delay(delayMillis)
    }
}
