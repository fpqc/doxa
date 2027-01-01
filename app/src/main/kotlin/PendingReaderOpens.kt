package io.github.fpqc.doxa

import androidx.annotation.MainThread
import io.github.fpqc.doxa.shared.search.SharedLibrarySearchDeepLink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Library lookups and text-tab switches may suspend before a reader session starts.
 * Supersede the pending request without invalidating the book still loading underneath.
 */
internal class PendingReaderOpens(private val reader: StateFlow<ReaderScreenState>) {
    // Startup enters the queue before any explicit choice, even though its lookup runs later.
    val startup = Request(textTab = null)
    private var latest: Request? = startup

    inner class Request internal constructor(val textTab: String?) {
        private val session = reader.value.readerOpenId

        @MainThread
        fun isCurrent(): Boolean = latest === this && reader.value.readerOpenId == session

        /** A late lookup may neither open an old book nor report an error for it. */
        @MainThread
        suspend inline fun <T : Any> resolve(load: () -> T?, missing: () -> Unit): T? {
            if (!isCurrent()) return null
            val result = load()
            if (!isCurrent()) return null
            if (result == null) missing()
            return result
        }
    }

    @MainThread
    fun begin(textTab: String? = null): Request = Request(textTab).also { latest = it }

    /** A close in the library may leave the active reader session unchanged. */
    @MainThread
    fun cancelTextTab(bookId: String? = null) {
        val pending = latest?.textTab ?: return
        if (bookId == null || pending == bookId) latest = null
    }
}

/** A suspended locator lookup may finish after a different hit opens, even in the same book. */
internal fun MutableStateFlow<ReaderScreenState>.claimSearchLink(
    readerOpenId: Long,
    expected: SharedLibrarySearchDeepLink,
): Boolean {
    while (true) {
        val current = value
        if (current.readerOpenId != readerOpenId || current.librarySearchDeepLink !== expected) return false
        if (compareAndSet(current, current.copy(librarySearchDeepLink = null))) return true
    }
}
