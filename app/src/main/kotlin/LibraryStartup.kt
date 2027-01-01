package io.github.fpqc.doxa

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** One cold collection on startup. Keep the gate only, never the inventory. */
internal class LibraryStartup {
    private val released = MutableStateFlow(false)
    val ready = released.asStateFlow()

    suspend fun awaitFirstInventory(inventory: Flow<*>) {
        try {
            withTimeoutOrNull(10_000) { inventory.first() }
        } catch (_: Exception) {
            // As before, a failed or empty stream cannot strand startup tasks.
        }
        currentCoroutineContext().ensureActive()
        released.value = true
    }

    suspend fun awaitDelay(delayMillis: Long) {
        ready.first { it }
        delay(delayMillis)
    }
}
