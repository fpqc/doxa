package io.github.fpqc.doxa.shared.ui

import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One gesture. Keep the thumb live while coalescing expensive page previews. */
internal class OverviewScrubPreview(
    private val scope: CoroutineScope,
    private val intervalMillis: Int = 200,
    private val preview: (Float) -> Unit,
) {
    private var previousTime: Long? = null
    private var previousX = 0f
    private var last: Float? = null
    private var fastWindow = false
    private var waiting: Job? = null
    private var queued: Float? = null

    fun move(xDp: Float, timeMillis: Long, value: Float) {
        val elapsed = timeMillis - (previousTime ?: timeMillis)
        val fast = elapsed > 0 && abs(xDp - previousX) * 1000 > 20 * elapsed
        previousX = xDp
        previousTime = timeMillis
        // A fast drag can cross dozens of spreads per display frame. Keep only the
        // newest destination, without restarting the timer on each move (debounce
        // would freeze the cards until the finger stopped). Accelerate immediately
        // out of a slow window. Stay at this cadence through pauses or reversals.
        if (waiting == null || (fast && !fastWindow)) {
            waiting?.cancel()
            queued = null
            publish(value)
            fastWindow = fast
            waitForPreview()
        } else {
            queued = value.takeUnless { it == last }
        }
    }

    private fun publish(value: Float) {
        if (value != last) preview(value)
        last = value
    }

    private fun waitForPreview() {
        waiting = scope.launch {
            while (true) {
                delay(if (fastWindow) intervalMillis.coerceAtLeast(1).toLong() else 1000L)
                val next = queued ?: break
                queued = null
                publish(next)
            }
            waiting = null
        }
    }

    fun finish() {
        waiting?.cancel()
        queued?.let { publish(it) }
        queued = null
    }
}
