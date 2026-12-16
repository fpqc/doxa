package com.aryan.reader.epubreader

import com.aryan.reader.paginatedreader.Locator
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

internal sealed interface EpubWebPosition {
    data class Exact(val locator: Locator, val cfi: String) : EpubWebPosition
    data object Unavailable : EpubWebPosition
    data object Replaced : EpubWebPosition
}

/** Each query owns its reply. A miss allows a caller-specific fallback, but a
 * superseded document must never cause a save or a renderer change. */
internal suspend fun captureWebPosition(
    settled: Boolean,
    current: () -> Boolean,
    query: ((String?) -> Unit) -> Unit,
    resolve: suspend (String) -> Locator?,
): EpubWebPosition {
    if (!current()) return EpubWebPosition.Replaced
    if (!settled) return EpubWebPosition.Unavailable
    val raw = withTimeoutOrNull(CAPTURE_LIVE_POSITION_TIMEOUT_MS) {
        suspendCancellableCoroutine<String?> { reply ->
            try {
                query { if (reply.isActive) reply.resume(it) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RuntimeException) {
                // The view can be torn down before evaluateJavascript runs.
                if (reply.isActive) reply.resume(null)
            }
        }
    }
    if (!current()) return EpubWebPosition.Replaced
    val cfi = readingPositionCfiFromJavascriptResult(raw) ?: return EpubWebPosition.Unavailable
    val locator = resolve(cfi)
    if (!current()) return EpubWebPosition.Replaced
    return if (locator == null) EpubWebPosition.Unavailable else EpubWebPosition.Exact(locator, cfi)
}
