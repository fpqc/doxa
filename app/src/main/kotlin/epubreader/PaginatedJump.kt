package io.github.fpqc.doxa.epubreader

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.paginatedreader.OverviewSpline
import io.github.fpqc.doxa.paginatedreader.IPaginator
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** Keep both endpoints and their seven neighbours, independent of pagination and cache state. */
internal class OverviewRoute(val start: Int, val target: Int) {
    val direction = target.compareTo(start)
    val steps = abs(target - start).coerceAtMost(15)
    private val skip = target - start - direction * steps

    // Fit to screen recordings in card pitches. No dependency on device density or book length.
    fun durationMillis(initialOffset: Float = 0f): Int =
        (590.0 * (steps.toDouble() - initialOffset).coerceAtLeast(0.0).pow(ln(.9) / ln(.78))).roundToInt()

    fun page(step: Int): Int = start + direction * step + if (step >= 8) skip else 0

    // Express the fraction relative to the real page, including either side of the skipped middle.
    inline fun frame(position: Float, show: (Int, Float) -> Unit) {
        val step = position.roundToInt().coerceIn(0, steps)
        show(page(step), (position - step) * direction)
    }

    // The pager can show a sliver of the next card before its centre crosses the join.
    fun visiblePage(slot: Int, center: Int): Int {
        if (skip == 0 || slot <= minOf(start, target) || slot >= maxOf(start, target)) return slot
        val fromStart = direction * (slot - start)
        val fromEnd = direction * (target - slot)
        if (fromStart < 8 || fromEnd < 8) return slot
        return when {
            fromStart == 8 && direction * (center - start) < 8 -> slot + skip
            fromEnd == 8 && direction * (target - center) < 8 -> slot - skip
            else -> slot
        }
    }
}

/** Publish a new target before waiting for the pager to cancel its previous scroll. */
internal class PendingSpread {
    private class Request(val spread: Int)
    private var latest by mutableStateOf<Request?>(null)
    val spread get() = latest?.spread

    suspend fun step(action: EpubPageTap, current: Int, count: Int, turn: suspend (Int) -> Unit) {
        val target = action.destination(spread ?: current, count) ?: return
        during(target) { turn(target) }
    }

    suspend fun during(target: Int, scroll: suspend () -> Unit) {
        val request = Request(target)
        latest = request
        try {
            scroll()
        } finally {
            if (latest === request) latest = null
        }
    }
}

/** One controller per reader. All discrete navigation resolves a spread before entering here. */
class PaginatedJump internal constructor(
    private val pager: PagerState,
    private val animationsEnabled: Boolean,
    internal val followingPreview: () -> Boolean,
) {
    internal val contentDrags = androidx.compose.foundation.interaction.MutableInteractionSource()
    internal var motion: io.github.fpqc.composecontent.ResidentMotion? = null

    // PagerState remains the persistence and speech cursor. Never scroll it through intermediate frames.
    internal suspend fun present(target: Int, millis: Int): Boolean = with(pager) {
        val controller = motion ?: return false
        scroll {
            if (target !in 0 until pager.pageCount) return@scroll
            updateTargetPage(target)
            if (!controller.animateTo(target, millis)) controller.reset()
            if (target in 0 until pager.pageCount) updateCurrentPage(target)
        }
        true
    }

    // Reader taps are relative. A second tap can arrive before the retained curl
    // commits its cursor. Keep this independent of the absolute overview thumb.
    private val pendingTurn = PendingSpread()

    internal suspend fun tap(action: EpubPageTap, turn: suspend (Int) -> Unit) {
        if (motion == null) {
            action.destination(pager.currentPage, pager.pageCount)?.let { turn(it) }
            return
        }
        pendingTurn.step(action, pager.currentPage, pager.pageCount) { target ->
            // A reversal to the still-current page must cancel the outstanding animation.
            if (target == pager.currentPage) present(target, 0) else turn(target)
        }
    }

    // The route skips the middle of a long jump. Those frames are previews, not slider input.
    private val targetState = PendingSpread()
    internal val sliderTarget get() = targetState.spread

    internal var pageForSlot by mutableStateOf<((Int) -> Int)?>(null)
        private set

    // A final flush and the release callback can name the same target in one frame.
    // Let that animation finish. A different target takes over via the pager scroll mutex.
    internal suspend fun redirectOverview(target: Int) {
        if (target != sliderTarget) toSpread(target)
    }

    // A spread index may still exist after rotation but refer to a different passage.
    // Only a tap that lands in its original layout can close overview and retarget speech.
    @Composable
    internal fun rememberOverviewSelection(layout: IPaginator?, close: (Int) -> Unit): (Int) -> Unit {
        val scope = key(this, layout) { rememberCoroutineScope() }
        val onLanding by rememberUpdatedState(close)
        return { spread ->
            scope.launch {
                toSpread(spread)
                if (isActive && spread in 0 until pager.pageCount && pager.currentPage == spread) onLanding(spread)
            }
        }
    }

    internal suspend fun toSpread(target: Int) = with(pager) {
        if (target !in 0 until pageCount) return@with
        targetState.during(target) { move(target) }
    }

    private suspend fun move(target: Int) {
        if (!present(target, 0)) travel(target)
    }

    private suspend fun travel(target: Int) = with(pager) {
        if (!animationsEnabled || target == currentPage) {
            scrollToPage(target)
            return@with
        }
        scroll {
            val route = OverviewRoute(currentPage, target)
            val initial = currentPageOffsetFraction * route.direction
            val duration = route.durationMillis(initial)
            pageForSlot = { slot -> route.visiblePage(slot, currentPage) }
            try {
                updateTargetPage(target)
                animate(
                    initial, route.steps.toFloat(),
                    animationSpec = tween(duration, easing = OverviewSpline.curve)
                ) { position, _ ->
                    route.frame(position) { page, fraction -> updateCurrentPage(page, fraction) }
                }
            } finally {
                pageForSlot = null
            }
        }
    }
}
