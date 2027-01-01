package io.github.fpqc.doxa.tts

import io.github.fpqc.doxa.shared.advanceSharedSleepTimer
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One countdown for the listening service, independent of chapter and screen lifetime. */
internal class BookSleepTimer(
    private val scope: CoroutineScope,
    private val isPlaying: () -> Boolean,
    private val onExpire: suspend (minutes: Int) -> Unit,
) {
    private val active = AtomicReference<Job?>(null)

    fun setMinutes(minutes: Int) {
        if (minutes <= 0) return cancel()
        val next = scope.launch(start = CoroutineStart.LAZY) {
            var remaining = minutes * 60
            while (remaining > 0) {
                delay(1_000L)
                remaining = advanceSharedSleepTimer(remaining, isPlaying())
            }
            // Saving progress can suspend. Keep this job cancellable through that save.
            onExpire(minutes)
        }
        active.getAndSet(next)?.cancel()
        // A superseded save can finish after the replacement timer starts.
        next.invokeOnCompletion { active.compareAndSet(next, null) }
        next.start()
    }

    fun cancel() {
        active.getAndSet(null)?.cancel()
    }
}
