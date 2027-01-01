package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Main-thread owner. Only a temporary pause can expire into a running session. */
internal class EpubAutoScrollSession(private val scope: CoroutineScope) {
    private enum class Mode { CLOSED, PAUSED, SCROLLING, TEMPORARY_PAUSE }

    private var mode by mutableStateOf(Mode.CLOSED)
    private var resumeJob: Job? = null

    val active get() = mode != Mode.CLOSED
    val playing get() = mode == Mode.SCROLLING || temporarilyPaused
    val temporarilyPaused get() = mode == Mode.TEMPORARY_PAUSE
    val scrolling get() = mode == Mode.SCROLLING

    fun start() = change(Mode.SCROLLING)
    fun stop() = change(Mode.CLOSED)

    fun pause() {
        if (active) change(Mode.PAUSED)
    }

    fun toggle() {
        if (!active) return
        if (playing) pause() else start()
    }

    fun pauseTemporarily(durationMs: Long) {
        if (!playing) return
        change(Mode.TEMPORARY_PAUSE)
        resumeJob = scope.launch {
            delay(durationMs)
            resumeJob = null
            mode = Mode.SCROLLING
        }
    }

    private fun change(next: Mode) {
        resumeJob?.cancel()
        resumeJob = null
        mode = next
    }
}
