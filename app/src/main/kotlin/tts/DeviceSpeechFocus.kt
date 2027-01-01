package io.github.fpqc.doxa.tts

import io.github.fpqc.doxa.shared.LocalTtsInterruptionEvent
import io.github.fpqc.doxa.shared.LocalTtsInterruptionState
import io.github.fpqc.doxa.shared.reduce
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One outstanding hand-off and one interruption policy, both confined to the player looper. */
internal class DeviceSpeechFocus(
    private val scope: CoroutineScope,
    private val current: (Int) -> Boolean,
    private val requestFocus: () -> Boolean,
    private val resume: (LocalTtsUtterance) -> Unit,
    private val exhausted: (LocalTtsUtterance) -> Unit,
    private val main: CoroutineDispatcher = Dispatchers.Main,
) {
    private var interruption = LocalTtsInterruptionState()
    private var pending: LocalTtsUtterance? = null
    private var retry: Job? = null

    fun transition(event: LocalTtsInterruptionEvent) =
        interruption.reduce(event).also { interruption = it.state }.action

    fun reset() {
        interruption = LocalTtsInterruptionState()
        clearHeld()
    }

    fun clearHeld() {
        pending = null
        retry?.cancel()
        retry = null
    }

    // A transient interruption can land right between chapters. Some devices send no
    // gain callback after refusing focus, so retry twice before surfacing the error.
    fun hold(utterance: LocalTtsUtterance) {
        clearHeld()
        pending = utterance
        retry = scope.launch(main) {
            repeat(2) {
                delay(600L)
                if (pending !== utterance) return@launch
                resumeHeld()
                if (pending !== utterance) return@launch
            }
            retry = null
            pending = null
            exhausted(utterance)
        }
    }

    fun resumeHeld() {
        val held = pending ?: return
        if (!current(held.generation)) {
            clearHeld()
            return
        }
        if (!requestFocus()) return
        clearHeld()
        resume(held)
    }
}
