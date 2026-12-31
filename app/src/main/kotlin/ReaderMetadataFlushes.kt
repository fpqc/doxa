package io.github.fpqc.doxa

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

internal const val CLOUD_READING_POSITION_FLUSH_INTERVAL_MILLIS = 2L * 60L * 1_000L

/** Room saves each change immediately. Batch folder sidecar writes across pages and books. */
internal class ReaderMetadataFlushes(
    private val scope: CoroutineScope,
    private val markDirty: (String) -> Unit,
    private val flushFolderMetadata: suspend (String, String) -> Unit,
) {
    private val pending = ConcurrentHashMap.newKeySet<String>()
    private var ticker: Job? = null
    private val lock = Mutex()

    fun remove(bookId: String) { pending.remove(bookId) }
    fun retry(bookId: String) { pending.add(bookId) }

    fun schedule(bookId: String, reason: String) {
        markDirty(bookId)
        // Folder writes work offline. Resolve eligibility on the slow flush
        // cadence so turning a page never needs an extra Room lookup.
        pending.add(bookId)
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            // Leading-edge ticker: while reading continues this fires every
            // CLOUD_READING_POSITION_FLUSH_INTERVAL_MILLIS, and the loop exits
            // once nothing is pending, so an idle app holds no timer.
            while (isActive && pending.isNotEmpty()) {
                delay(CLOUD_READING_POSITION_FLUSH_INTERVAL_MILLIS)
                flush(reason = "interval")
            }
        }
    }

    /**
     * Push every book whose local position changed since the last flush. A
     * flush already in flight wins; the caller re-marks on its next save.
     */
    suspend fun flush(reason: String) {
        if (pending.isEmpty()) return
        if (!lock.tryLock()) return
        try {
            val bookIds = pending.toList()
            if (bookIds.isEmpty()) return
            pending.removeAll(bookIds.toSet())
            for (bookId in bookIds) {
                flushFolderMetadata(bookId, reason)
            }
        } finally {
            lock.unlock()
        }
    }
}
