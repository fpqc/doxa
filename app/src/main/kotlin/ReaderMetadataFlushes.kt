package io.github.fpqc.doxa

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

internal const val CLOUD_READING_POSITION_FLUSH_INTERVAL_MILLIS = 2L * 60L * 1_000L

/** Room saves each change immediately. Batch remote work across pages and books. */
internal class ReaderMetadataFlushes(
    private val scope: CoroutineScope,
    private val markDirty: (String) -> Unit,
    private val syncDeviceLogLabel: () -> String,
    private val flushBookMetadataToCloud: suspend (String, String) -> Unit,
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
        logCloudSyncTrace {
            "android.position.pending book=$bookId trigger=$reason pending=${pending.size}"
        }
        // Local-only by design: this marks the book for a later cloud flush and
        // never touches the network. Logged so "position saved but nothing
        // reached the cloud" is explainable from one tag.
        cloudSyncEvent(
            plane = CloudSyncPlaneLibrary,
            dir = CloudSyncDirNone,
            event = "position_local_write",
            scope = cloudFolderSafeId(bookId),
            device = syncDeviceLogLabel(),
            details = "trigger=$reason pending=${pending.size} target=room",
        )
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
            cloudSyncEvent(
                plane = CloudSyncPlaneLibrary,
                dir = CloudSyncDirPush,
                event = "position_batch_flush",
                scope = "batch",
                device = syncDeviceLogLabel(),
                details = "trigger=$reason books=${bookIds.size}",
            )
            for (bookId in bookIds) {
                flushBookMetadataToCloud(bookId, reason)
            }
        } finally {
            lock.unlock()
        }
    }
}
