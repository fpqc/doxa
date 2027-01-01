package io.github.fpqc.doxa

import androidx.annotation.MainThread
import io.github.fpqc.doxa.shared.search.SharedLibrarySearchDeepLink
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Library lookups and text-tab switches may suspend before a reader session starts.
 * Supersede the pending request without invalidating the book still loading underneath.
 */
internal class PendingReaderOpens(private val reader: MutableStateFlow<ReaderScreenState>) {
    // Startup enters the queue before any explicit choice, even though its lookup runs later.
    val startup = Request(textTab = null)
    private var latest: Request? = startup

    @MainThread
    fun hasLiveLookup(): Boolean = latest !== startup && latest?.isCurrent() == true

    inner class Request internal constructor(
        val textTab: String?,
        private val importing: Boolean = false,
        internal val switching: Boolean = false,
    ) {
        private val session = reader.value.readerOpenId

        @MainThread
        fun isCurrent(): Boolean = latest === this && reader.value.readerOpenId == session

        // Replaying a tap in selection mode would silently toggle the downloaded row.
        @MainThread
        fun canOpenDownload(): Boolean = isCurrent() && reader.value.contextualActionItems.isEmpty()

        /** Release only our own provider spinner, before handing off to a reader or another lookup. */
        @MainThread
        fun finishImport(error: String? = null): Boolean {
            if (!importing || !isCurrent()) return false
            latest = null
            reader.update { state ->
                if (state.readerOpenId != session) return false
                state.copy(
                    isLoading = state.readerSession.isLoading,
                    isTemporaryExternalOpen = false,
                    errorMessage = error,
                )
            }
            return true
        }

        /** Release the recovery gate on a terminal result, including an unavailable target. */
        @MainThread
        fun finishLookup(): Boolean {
            if (importing || !isCurrent()) return false
            latest = null
            return true
        }

        /** A late lookup may neither open an old book nor report an error for it. */
        @MainThread
        suspend inline fun <T : Any> resolve(load: () -> T?, missing: () -> Unit): T? {
            if (!isCurrent()) return null
            val result = load()
            if (!finishLookup()) return null
            if (result == null) missing()
            return result
        }
    }

    @MainThread
    fun begin(textTab: String? = null): Request {
        if (latest?.switching == true && latest?.isCurrent() == true) {
            reader.update { it.copy(isLoading = it.readerSession.isLoading) }
        } else {
            latest?.finishImport()
        }
        return Request(textTab).also { latest = it }
    }

    @MainThread
    fun reserveSwitch(): Request {
        latest?.finishImport()
        reader.update { it.reserveReaderOpen() }
        return Request(textTab = null, switching = true).also { latest = it }
    }

    @MainThread
    fun beginImport(temporary: Boolean): Request {
        val request = Request(textTab = null, importing = true)
        latest = request
        reader.update {
            it.copy(
                isLoading = true,
                isTemporaryExternalOpen = temporary,
                errorMessage = null,
            ).withClearedLibraryBookSelection()
        }
        return request
    }

    @MainThread
    fun close() {
        latest = null
        reader.update { it.closeDocument() }
    }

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

/** A verified download reaches Main after IO. A newer tap can replace even the same ID in between. */
internal class PendingDownloadOpen {
    private class Tap(val id: String, val request: PendingReaderOpens.Request)
    private val target = AtomicReference<Tap?>()

    @MainThread
    fun await(id: String, request: PendingReaderOpens.Request) {
        if (request.isCurrent()) target.set(Tap(id, request))
    }

    fun forBook(id: String): PendingReaderOpens.Request? = target.get()?.takeIf { it.id == id }?.request

    @MainThread
    fun consume(request: PendingReaderOpens.Request): Boolean {
        val tap = target.get() ?: return false
        return tap.request === request && target.compareAndSet(tap, null) && request.canOpenDownload()
    }

    fun clear(id: String? = null) {
        if (id == null) target.set(null)
        else target.get()?.takeIf { it.id == id }?.let { target.compareAndSet(it, null) }
    }
}
