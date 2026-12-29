package io.github.fpqc.doxa.shared.ui

import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One gesture. Keep the thumb live while coalescing slow page previews. */
internal class OverviewScrubPreview(
    private val scope: CoroutineScope,
    private val preview: (Float) -> Unit,
) {
    private var previousTime: Long? = null
    private var previousX = 0f
    private var last: Float? = null
    private var waiting: Job? = null
    private var queued: Float? = null

    fun move(xDp: Float, timeMillis: Long, value: Float) {
        val elapsed = timeMillis - (previousTime ?: timeMillis)
        val fast = elapsed > 0 && abs(xDp - previousX) * 1000 > 20 * elapsed
        previousX = xDp
        previousTime = timeMillis
        if (fast) {
            waiting?.cancel()
            waiting = null
            queued = null
            publish(value)
        } else if (waiting == null) {
            publish(value)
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
                delay(1000)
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
