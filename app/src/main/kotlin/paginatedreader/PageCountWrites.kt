package io.github.fpqc.doxa.paginatedreader

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A checkpoint encodes the entire book and prunes both caches. Keep the first
 * useful count, coalesce subsequent files, and drain on completion or close.
 * The mutex prevents an older partial snapshot from overwriting the final one.
 * The live page map and per-file page writes are never delayed.
 */
internal class PageCountWrites(private val scope: CoroutineScope, private val save: suspend () -> Unit) {
    private val writer = Mutex()
    private var first = true
    private var pending = 0

    @Synchronized fun changed(complete: Boolean) {
        pending++
        if (first || complete || pending >= 16) flush()
        first = false
    }

    @Synchronized fun flush() {
        if (pending == 0) return
        pending = 0
        scope.launch { writer.withLock { save() } }
    }
}
