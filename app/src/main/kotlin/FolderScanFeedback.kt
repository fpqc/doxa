package io.github.fpqc.doxa

import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** One foreground observer for the REPLACE slot shared by startup and user-initiated scans. */
internal class FolderScanFeedback(private val state: MutableStateFlow<ReaderScreenState>) {
    private var current: UUID? = null
    private var visible = false
    private var observer: Job? = null

    // Startup enqueues on IO, gestures on Main. Register in enqueue order, not
    // the order the observers reach Main. Only the observation job belongs here.
    @Synchronized
    fun replace(id: UUID, showFeedback: Boolean, failure: String, enqueue: () -> Boolean): Boolean {
        // A rejected REPLACE leaves any previous work running. Keep observing
        // that ID and preserve its visible progress until it actually finishes.
        if (!enqueue()) {
            if (showFeedback) {
                if (current != null && visible) state.update { it.copy(errorMessage = failure) }
                else reportFailure(failure)
            }
            return false
        }
        visible = showFeedback || (current != null && visible)
        current = id
        observer?.cancel()
        observer = null
        return true
    }

    @Synchronized
    fun observe(id: UUID, job: Job): Boolean {
        if (id != current) return false
        observer = job
        return true
    }

    @Synchronized
    fun running(id: UUID, message: String) {
        if (id != current || !visible) return
        val progress = BannerDelivery(message, isPersistent = true)
        state.update {
            // ENQUEUED and RUNNING commonly report the same persistent notice.
            if (it.isRefreshing && !it.isLoading && it.bannerMessage == progress.content) it
            else it.copy(isLoading = false, isRefreshing = true, bannerDelivery = progress)
        }
    }

    @Synchronized
    fun succeeded(id: UUID, folders: List<SyncedFolder>, now: Long, message: String) {
        if (id != current) return
        val notify = visible
        current = null
        observer = null
        state.update {
            it.copy(
                isLoading = false,
                isRefreshing = false,
                bannerDelivery = if (notify) BannerDelivery(message) else it.bannerDelivery,
                lastFolderScanTime = now,
                syncedFolders = folders,
            )
        }
    }

    @Synchronized
    fun failed(id: UUID, message: String) {
        if (id != current) return
        current = null
        observer = null
        if (visible) reportFailure(message)
    }

    private fun reportFailure(message: String) {
        state.update {
            it.copy(isLoading = false, isRefreshing = false, errorMessage = message, bannerDelivery = null)
        }
    }
}
