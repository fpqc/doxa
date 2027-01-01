package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Local extraction tracks the source page. A service rebind restores only the display index. */
internal fun nextPdfSpeechPage(
    sourcePage: Int?,
    serviceDisplayPage: Int?,
    sourceCount: Int,
    toSource: (Int) -> Int?,
    toDisplay: (Int) -> Int?,
): Int? {
    val last = sourcePage ?: serviceDisplayPage?.let(toSource) ?: return null
    if (last < 0 || last >= sourceCount - 1) return null
    return toDisplay(last + 1)
}

/** One document owns both the pager move and the extraction that follows it. */
internal class PdfSpeechAdvance(private val scope: CoroutineScope) {
    private data class Permission(val version: Long, val page: Int, val offset: Int?)
    private var permission: Permission? = null
    private var dispatched: Long? = null
    private var pending: Job? = null
    private var automaticSlot: Int? = null
    var moving = false
        private set
    var advancing by mutableStateOf(false)
        private set

    fun awaitPermission(version: Long, page: Int, offset: Int?) {
        permission = Permission(version, page, offset)
    }

    fun consumePermission(version: Long, start: (Int, Int?) -> Unit) {
        val target = permission ?: return
        permission = null
        if (target.version == version) start(target.page, target.offset)
    }

    // Binding to Media3 can outlive text extraction. A turn can still cancel this
    // start until the service reports playback, but must never stop a newer request.
    fun sent(request: Long) {
        dispatched = request
    }

    fun acknowledged() {
        dispatched = null
    }

    fun cancelForTurn(request: Long): Boolean {
        val awaitingPlayback = dispatched == request
        cancel()
        return awaitingPlayback
    }

    fun cancel() {
        permission = null
        dispatched = null
        pending?.cancel()
        pending = null
        advancing = false
        moving = false
        automaticSlot = null
    }

    fun prepare(continuation: Boolean, read: suspend () -> Unit) {
        cancel()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                advancing = continuation
                read()
            } finally {
                if (pending === coroutineContext[Job]) {
                    advancing = false
                    moving = false
                    pending = null
                }
            }
        }
        pending = job
        job.start()
    }

    suspend fun reveal(slot: Int, settledSlot: Int, animate: suspend (Int) -> Unit) {
        advancing = true
        if (slot == settledSlot) return
        val owner = pending
        moving = true
        automaticSlot = slot
        try {
            animate(slot)
        } finally {
            if (pending === owner) moving = false
        }
    }

    // The settled-page effect may run after extraction has already returned.
    fun automaticChange(slot: Int): Boolean {
        if (moving) return true
        val expected = automaticSlot
        automaticSlot = null
        return slot == expected
    }
}
