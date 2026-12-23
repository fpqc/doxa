package io.github.fpqc.doxa.paginatedreader

import android.view.Choreographer
import androidx.compose.foundation.pager.PagerState
import io.github.fpqc.composecontent.ResidentMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.math.abs
import kotlin.math.roundToInt

/** Only a crossing changes the pager cursor. Sub-page positions go straight to the strip. */
internal class ResidentOverviewDrive(
    private val state: PagerState,
    private val motion: ResidentMotion,
    private val direction: Int,
    private val pitch: Float,
    private val reference: Float,
    private val spline: OverviewSpline,
) {
    private var position = state.currentPage.toDouble()
    private var running: Job? = null
    private var coast = 0.0
    private var carry = 0.0
    private var caughtAt = 0L
    private var dragging = false

    fun stop() {
        running?.cancel()
        running = null
        dragging = false
        coast = 0.0
    }

    fun synchronize(page: Int) {
        if (running == null && !dragging) position = page.toDouble()
    }

    fun press() {
        carry = coast
        caughtAt = System.nanoTime()
        stop()
    }

    fun drag(pixels: Float) {
        dragging = true
        val last = state.pageCount - 1
        if (last < 0) return
        position = (position - direction * pixels / pitch).coerceIn(0.0, last.toDouble())
        val nearest = position.roundToInt()
        if (nearest != state.currentPage) state.requestScrollToPage(nearest)
        motion.position(position)
    }

    suspend fun release(velocity: Float, animate: Boolean) = with(state) {
        dragging = false
        val last = pageCount - 1
        if (last < 0) return@with
        val own = -direction * velocity.toDouble() / reference
        val elapsed = (System.nanoTime() - caughtAt) / 1e9
        val bonus = if (own * carry > 0) carry * (1.0 - elapsed / .35).coerceIn(0.0, 1.0) else 0.0
        val velocityPages = own + bonus
        val flight = OverviewFlight(position, velocityPages, last,
            settlePage = if (!animate || abs(velocityPages) <= .10) position.roundToInt().toDouble() else null,
            referenceStridesPerPage = (pitch / reference).toDouble(), spline = spline)
        val owner = currentCoroutineContext()[Job]
        running = owner
        try {
            scroll {
                updateTargetPage(flight.target.roundToInt())
                val clock = Choreographer.getInstance()
                val start = System.nanoTime()
                var previous = start
                while (true) {
                    val time = if (!animate || flight.duration <= 0.0) start else
                        suspendCancellableCoroutine<Long> { c ->
                            val callback = Choreographer.FrameCallback { c.resumeWith(Result.success(it)) }
                            c.invokeOnCancellation { clock.removeFrameCallback(callback) }
                            clock.postFrameCallback(callback)
                        }
                    val seconds = if (animate) (time - start).coerceAtLeast(0) / 1e9 else flight.duration
                    val next = flight.position(seconds)
                    if (time > previous) coast = (next - position) * pitch / reference * 1e9 / (time - previous)
                    previous = time
                    position = next
                    val index = next.roundToInt()
                    if (index !in 0 until pageCount) break
                    if (index != currentPage) updateCurrentPage(index)
                    motion.position(next)
                    if (seconds >= flight.duration || next == flight.target) break
                }
            }
        } finally {
            if (running === owner) {
                running = null
                coast = 0.0
                position = currentPage.toDouble()
                motion.position(position)
            }
        }
    }

    fun pageAt(x: Float, y: Float, projection: io.github.fpqc.composecontent.StripProjection): Int? {
        val nearest = position.roundToInt()
        val slot = projection.hit(x, y, ((position - nearest) * direction).toFloat()) ?: return null
        return (nearest + direction * slot).takeIf { it in 0 until state.pageCount }
    }
}
