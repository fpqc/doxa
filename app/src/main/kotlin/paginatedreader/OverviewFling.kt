package io.github.fpqc.doxa.paginatedreader

import android.hardware.SensorManager
import android.view.ViewConfiguration
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sign

private const val ReferenceStrideDp = 986.0 / 3.0

/** Android's OverScroller.SplineOverScroller equations, in portrait reference strides.
 * The Pixel recordings put overview friction at 1.515 times the system scroll friction.
 */
internal class OverviewSpline(scrollFriction: Double = .015, maxVelocityDp: Double = 8000.0) {
    private val maxSpeed = maxVelocityDp / ReferenceStrideDp
    private val deceleration = 1.515 * scrollFriction *
        (SensorManager.GRAVITY_EARTH * 39.37 * 160 * .84 / ReferenceStrideDp)

    fun distance(speed: Double): Double =
        deceleration * (Inflexion * abs(speed).coerceAtMost(maxSpeed) / deceleration).pow(rate / (rate - 1))

    // Eliminate velocity between Android's distance and duration equations. This also
    // gives the duration of a spline whose distance has been adjusted to land on a page.
    fun duration(distance: Double): Double = (abs(distance) / deceleration).pow(1 / rate)

    companion object {
        private const val Inflexion = .35
        private val rate = ln(.78) / ln(.9)
        val curve = CubicBezierEasing(.175f, .5f, .35f, 1f)
        // Swapping the x and y controls gives the time at 95% of the spline distance.
        val timeAt95 = CubicBezierEasing(.5f, .175f, 1f, .35f).transform(.95f).toDouble()
        // OverScroller interpolates velocity across the enclosing hundredth of its spline.
        private val sample = floor(timeAt95 * 100).toInt()
        val slopeAt95 = 100.0 * (curve.transform((sample + 1) / 100f) - curve.transform(sample / 100f))
    }
}

internal interface OverviewMotion {
    val target: Double
    val duration: Double
    fun position(seconds: Double): Double
}

internal class OverviewFlight(
    private val release: Double,
    speed: Double,
    private val lastPage: Int,
    settlePage: Double? = null,
    referenceStridesPerPage: Double = 1.0,
    spline: OverviewSpline = OverviewSpline(),
) : OverviewMotion {
    private val natural = spline.distance(speed) / referenceStridesPerPage
    private val freeCoast = abs(speed) >= 14
    private val bias = if (abs(speed) > .15 && !freeCoast) .24 else 0.0
    private val landing = settlePage ?: if (abs(speed) > 0 && abs(speed) <= .10) {
        release
    } else {
        floor(release + sign(speed) * (natural + bias) + .5)
    }
    override val target = landing.coerceIn(0.0, lastPage.toDouble())
    private val travel = landing - release
    // Stop the spline coast at or before the landing. Ease any remaining
    // fraction into the last part of the flight so rounding never moves a frame.
    private val distance = if (freeCoast) sign(travel) * minOf(natural, abs(travel)) else travel
    private val coastDuration = spline.duration(distance * referenceStridesPerPage)
    private val time95 = coastDuration * OverviewSpline.timeAt95
    private val extendTail = abs(travel) > abs(distance)
    private val tailDistance = travel - distance * .95
    override val duration = if (extendTail) {
        val speedAt95 = distance * OverviewSpline.slopeAt95 / coastDuration
        time95 + 2 * tailDistance / speedAt95
    } else coastDuration

    override fun position(seconds: Double): Double {
        if (seconds >= duration) return target
        if (extendTail && seconds >= time95) {
            val timeLeft = (duration - seconds) / (duration - time95)
            return (landing - tailDistance * timeLeft * timeLeft).coerceIn(0.0, lastPage.toDouble())
        }
        val time = (seconds / coastDuration).coerceIn(0.0, 1.0).toFloat()
        return (release + distance * OverviewSpline.curve.transform(time)).coerceIn(0.0, lastPage.toDouble())
    }
}

/** A tap catches the nearest page while the old coast runs on briefly before returning. */
internal class OverviewTapStop(
    private val previous: OverviewMotion,
    private val elapsed: Double,
    caughtAt: Double,
    lastPage: Int,
    spline: OverviewSpline = OverviewSpline(),
) : OverviewMotion {
    private val coast = .30
    private val settle = OverviewFlight(previous.position(elapsed + coast), 0.0, lastPage,
        settlePage = floor(caughtAt + .5), spline = spline)
    override val target = settle.target
    override val duration = coast + settle.duration
    override fun position(seconds: Double) = if (seconds < coast) previous.position(elapsed + seconds)
        else settle.position(seconds - coast)
}

internal fun Modifier.observeOverviewTouches(behavior: OverviewFlingBehavior): Modifier = pointerInput(behavior) {
    coroutineScope {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val caught = behavior.onPress() ?: return@awaitEachGesture
            val coast = launch { behavior.coastUnderFinger(caught) }
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val finger = event.changes.firstOrNull { it.id == down.id } ?: break
                    if ((finger.position - down.position).getDistance() > viewConfiguration.touchSlop ||
                        event.changes.size > 1) {
                        behavior.discardTap()
                        break
                    }
                    if (!finger.pressed && finger.uptimeMillis - down.uptimeMillis > 100) {
                        behavior.holdPosition()
                    }
                } while (finger.pressed)
            } finally {
                coast.cancel()
            }
        }
    }
}

// UP has no drag delta. Move immediately in its scroll mutation, then use
// the first frame callback for the next step. Later frames use actual time.
// Under a pressed finger only the callback moves the pager.
internal class OverviewFrameTime(refreshHz: Float?, resumeAt: Double = 0.0) {
    private val interval = if (refreshHz != null && refreshHz.isFinite() && refreshHz > 0f) {
        1.0 / refreshHz
    } else 0.0
    val atRelease = resumeAt + interval
    private var origin: Long? = null

    fun seconds(frameNanos: Long): Double {
        val start = origin ?: frameNanos.also { origin = it }
        return atRelease + (frameNanos - start) / 1e9
    }

    fun afterRelease(frameNanos: Long): Double = seconds(frameNanos) + interval
}

// Repeated swipes in retained mode catch a fraction of the previous coast.
// Speed is in portrait reference strides per second in either orientation.
internal fun overviewReleaseSpeed(own: Double, caught: Double, heldSeconds: Double): Double =
    if (own * caught > 0.0) own + caught * (1.0 - heldSeconds / .35).coerceIn(0.0, 1.0) else own

internal class OverviewFlingBehavior(
    private val pager: PagerState,
    density: Float,
    maxVelocityPx: Float,
    private val carryMomentum: Boolean,
    private val refreshHz: () -> Float?,
) : TargetedFlingBehavior {
    // The portrait reference stride was 986 px at 480 dpi. Equal-speed swipes
    // cover comparable physical distances after rotation, across different strides.
    private val referenceStridePx = density * ReferenceStrideDp
    private val spline = OverviewSpline(ViewConfiguration.getScrollFriction().toDouble(),
        maxVelocityPx.toDouble() / density)
    private var active: OverviewMotion? = null
    private var elapsed = 0.0
    private var tap: OverviewMotion? = null
    private var pressSeconds = 0.0

    private var coast = 0.0
    private var caught = 0.0
    private var caughtAt = 0L

    fun onPress(): OverviewMotion? {
        caught = if (carryMomentum && active is OverviewFlight) coast else 0.0
        caughtAt = System.nanoTime()
        pressSeconds = 0.0
        tap = active?.let { OverviewTapStop(it, elapsed,
            pager.currentPage.toDouble() + pager.currentPageOffsetFraction, pager.pageCount - 1, spline) }
        return tap
    }

    fun discardTap() { tap = null }

    fun holdPosition() {
        pressSeconds = 0.0
        val current = pager.currentPage.toDouble() + pager.currentPageOffsetFraction
        tap = OverviewFlight(current, 0.0, pager.pageCount - 1, settlePage = current, spline = spline)
    }

    suspend fun coastUnderFinger(caught: OverviewMotion) {
        val stride = pager.layoutInfo.pageSize + pager.layoutInfo.pageSpacing
        val clock = OverviewFrameTime(refreshHz())
        var previous = caught.position(0.0)
        do {
            val seconds = withFrameNanos(clock::seconds)
            pressSeconds = seconds.coerceAtMost(.10)
            val next = caught.position(pressSeconds)
            // Scrollable owns the gesture mutation until UP. Advance just its residual
            // coast without stealing the mutation from a finger that starts dragging.
            pager.dispatchRawDelta(((next - previous) * stride).toFloat())
            previous = next
        } while (seconds < .10)
    }

    override suspend fun ScrollScope.performFling(
        initialVelocity: Float,
        onRemainingDistanceUpdated: (Float) -> Unit,
    ): Float {
        val info = pager.layoutInfo
        val stride = info.pageSize + info.pageSpacing
        if (stride <= 0 || pager.pageCount == 0) return initialVelocity
        val release = pager.currentPage.toDouble() + pager.currentPageOffsetFraction
        val lastPage = pager.pageCount - 1
        val stopped = tap?.takeIf { initialVelocity == 0f }
        val speed = overviewReleaseSpeed(initialVelocity / referenceStridePx, caught,
            (System.nanoTime() - caughtAt) / 1e9)
        caught = 0.0
        coast = 0.0
        val flight = stopped ?: OverviewFlight(release, speed, lastPage,
            referenceStridesPerPage = stride / referenceStridePx, spline = spline)
        val resumeAt = if (stopped == null) 0.0 else pressSeconds
        tap = null
        active = flight
        elapsed = resumeAt
        var position = release
        try {
            onRemainingDistanceUpdated(((flight.target - release) * stride).toFloat())
            val clock = OverviewFrameTime(refreshHz(), resumeAt)
            var seconds = clock.atRelease
            while (true) {
                val dt = seconds - elapsed
                elapsed = seconds
                val next = flight.position(seconds)
                val delta = ((next - position) * stride).toFloat()
                val consumed = scrollBy(delta)
                if (carryMomentum && dt > 0.0) coast = consumed / referenceStridePx / dt
                position += consumed / stride.toDouble()
                onRemainingDistanceUpdated(((flight.target - position) * stride).toFloat())
                val atBoundary = next == flight.target && (next == 0.0 || next == lastPage.toDouble())
                if (abs(delta - consumed) > 1f || atBoundary || seconds >= flight.duration) break
                seconds = withFrameNanos(clock::afterRelease)
            }
            onRemainingDistanceUpdated(0f)
            return 0f
        } finally {
            active = null
        }
    }
}
