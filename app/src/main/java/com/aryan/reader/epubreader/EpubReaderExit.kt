package com.aryan.reader.epubreader

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/** Main thread, one per book. Stay closed during the outgoing navigation transition. */
internal class EpubReaderExit {
    var started = false
        private set

    fun request(scope: CoroutineScope, navigate: () -> Unit, save: suspend () -> Unit) {
        if (started) return
        started = true
        scope.launch {
            save()
            currentCoroutineContext().ensureActive()
            navigate()
        }
    }
}

/** Bound conversion as well as JavaScript. On a miss, disposal still flushes the
 * last known locator. Never manufacture a position for a replaced document. */
internal suspend fun saveWebPositionOnExit(
    capture: suspend () -> EpubWebPosition,
    save: (EpubWebPosition.Exact) -> Unit,
) {
    val position = try {
        withTimeoutOrNull(1500L) { capture() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Timber.w(failure, "WebView exit position unavailable")
        null
    }
    currentCoroutineContext().ensureActive()
    if (position is EpubWebPosition.Exact) save(position)
}