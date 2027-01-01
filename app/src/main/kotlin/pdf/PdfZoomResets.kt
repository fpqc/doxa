package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest

/** A tap belongs to cameras attached to this pane at that instant. Never replay it on mount. */
internal class PdfZoomResets {
    private val requests = MutableSharedFlow<Unit>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    fun request() {
        requests.tryEmit(Unit)
    }

    suspend fun observe(reset: suspend () -> Unit) {
        requests.collectLatest { reset() }
    }
}

internal fun needsPdfZoomReset(zoom: Float, fit: Float, locked: Boolean): Boolean =
    zoom > fit && !locked

/** Camera replacement, rotation and locking cancel any animation still writing to the old view. */
@Composable
internal fun PdfZoomResetEffect(requests: PdfZoomResets?, vararg camera: Any?, reset: suspend () -> Unit) {
    if (requests == null) return
    val latestReset by rememberUpdatedState(reset)
    LaunchedEffect(requests, *camera) {
        requests.observe { latestReset() }
    }
}
