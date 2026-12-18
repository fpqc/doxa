package io.github.fpqc.doxa.epubreader

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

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
