package com.aryan.reader.paginatedreader

import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.withFrameNanos
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sign

/** Release-to-rest trajectory in preview widths. The knots are median Pixel measurements
 * sampled every tenth of the time required to cover 95% of the coast. */
internal class OverviewFlight(
    private val release: Double,
    speed: Double,
    private val lastPage: Int,
) {
    private val natural = .0634 * abs(speed).coerceAtMost(24.34).pow(1.735)
    private val freeCoast = abs(speed) >= 14
    private val bias = if (abs(speed) > .15 && !freeCoast) .24 else 0.0
    private val landing = if (abs(speed) > 0 && abs(speed) <= .10) {
        release
    } else {
        floor(release + sign(speed) * (natural + bias) + .5)
    }
    val target = landing.coerceIn(0.0, lastPage.toDouble())
    private val distance = if (freeCoast) sign(speed) * natural else landing - release
    private val time95 = .40 * abs(distance).pow(.423)
    val duration = (if (freeCoast) 1.47 else 1.5) * time95

    fun position(seconds: Double): Double {
        if (seconds >= duration) return target
        val knot = (seconds.coerceAtLeast(0.0) / time95 * 10).coerceIn(0.0, 15.0)
        val i = knot.toInt().coerceAtMost(14)
        val fraction = progress[i] + (progress[i + 1] - progress[i]) * (knot - i)
        return (release + distance * fraction).coerceIn(0.0, lastPage.toDouble())
    }

    private companion object {
        val progress = doubleArrayOf(0.0, .1921, .3621, .5041, .6183, .7097, .7827, .8407,
            .8865, .9223, .95, .9706, .9851, .9943, .999, 1.0)
    }
}

internal class OverviewFlingBehavior(private val pager: PagerState) : TargetedFlingBehavior {
    override suspend fun ScrollScope.performFling(
        initialVelocity: Float,
        onRemainingDistanceUpdated: (Float) -> Unit,
    ): Float {
        val info = pager.layoutInfo
        val stride = info.pageSize + info.pageSpacing
        if (stride <= 0 || pager.pageCount == 0) return initialVelocity
        val release = pager.currentPage.toDouble() + pager.currentPageOffsetFraction
        // The reference overview's 986 px stride on a 1344 px viewport sets the speed unit.
        val referenceStride = info.viewportSize.width * (986.0 / 1344)
        if (referenceStride <= 0) return initialVelocity
        val lastPage = pager.pageCount - 1
        val flight = OverviewFlight(release, initialVelocity / referenceStride, lastPage)
        var position = release
        onRemainingDistanceUpdated(((flight.target - release) * stride).toFloat())
        val start = withFrameNanos { it }
        do {
            val seconds = withFrameNanos { (it - start) / 1e9 }
            val next = flight.position(seconds)
            val delta = ((next - position) * stride).toFloat()
            val consumed = scrollBy(delta)
            position += consumed / stride.toDouble()
            onRemainingDistanceUpdated(((flight.target - position) * stride).toFloat())
            val atBoundary = next == flight.target && (next == 0.0 || next == lastPage.toDouble())
            if (abs(delta - consumed) > 1f || atBoundary) break
        } while (seconds < flight.duration)
        onRemainingDistanceUpdated(0f)
        return 0f
    }
}
