package io.github.fpqc.doxa.paginatedreader

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyLayoutScrollScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import kotlinx.coroutines.CompletableDeferred
import kotlin.math.abs

/** A fresh identity even when two requests point at the same word. */
internal class NativeSearchJump(val target: Locator) {
    // Keep stable lazy indices and book-wide weights. Only suppress the synthetic
    // gaps between endpoints, and only while this request owns the scroll.
    fun skipsPlaceholder(start: Int, chapter: Int, loaded: Boolean): Boolean {
        if (loaded) return false
        val end = target.chapterIndex
        return chapter > minOf(start, end) && chapter < maxOf(start, end)
    }

    private val settled = CompletableDeferred<Unit>()
    suspend fun awaitLanding() = settled.await()
    fun cancel() = settled.cancel()
    fun finish() = settled.complete(Unit)
}

internal val searchScrollSpec = tween<Float>(
    durationMillis = 250,
    easing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f),
)

internal suspend fun ScrollableState.centerSearchLine(offset: Float, height: Float, animate: Boolean) {
    val distance = nativeVerticalCenteredScrollDelta(offset, height)
    if (abs(distance) <= 1f) return
    if (animate) animateScrollBy(distance, searchScrollSpec) else scrollBy(distance)
}

// Each frame spends a share of the remaining distance. The estimate can be
// replaced with measured line coordinates without starting another animation.
internal fun searchFrameShare(previous: Float, current: Float): Float = when {
    previous >= 1f || current <= previous -> 0f
    current >= 1f -> 1f
    else -> (current - previous) / (1f - previous)
}

internal fun searchFrameItem(first: Int, target: Int, share: Float): Int =
    first + ((target - first) * share).toInt()

// A stretch of unloaded chapters can fill the entire viewport with spacers.
// Keep normal chapter gaps when any real block is visible. Otherwise advance
// to content in the direction of travel, never past the selected occurrence.
internal inline fun searchVisibleBlock(
    first: Int,
    last: Int,
    target: Int,
    hasBlock: (Int) -> Boolean,
): Int? {
    if (last < first || target in first..last || (first..last).any(hasBlock)) return null
    val path = if (target > last) (last + 1)..target else (first - 1) downTo target
    return path.firstOrNull(hasBlock)
}

/** Keep one scroll mutation so a real drag can cancel the whole trip. */
internal suspend fun LazyListState.seekSearchLine(
    viewportHeight: Float,
    animated: Boolean,
    targetIndex: () -> Int,
    hasBlock: (Int) -> Boolean,
    lineOffset: () -> Float?,
): Boolean {
    val initial = lineOffset()
    if (initial != null) {
        centerSearchLine(initial, viewportHeight, animated)
        return true
    }
    val center = (viewportHeight / 2).toInt()
    var landed = false
    scroll {
        val scope = LazyLayoutScrollScope(this@seekSearchLine, this)
        var previous = 0f
        fun advance(fraction: Float) {
            val share = searchFrameShare(previous, fraction)
            previous = fraction
            if (share == 0f) return
            val target = targetIndex()
            if (target !in 0 until scope.itemCount) return
            val first = scope.firstVisibleItemIndex
            val last = scope.lastVisibleItemIndex
            val offset = if (target in first..last) lineOffset() else null
            if (offset != null) {
                scrollBy(nativeVerticalCenteredScrollDelta(offset, viewportHeight) * share)
                landed = fraction >= 1f
                return
            }
            // Sample long distances by item, avoiding layout of every crossed block.
            // Inside one viewport, scroll in pixels to avoid stepping by paragraph.
            val item = searchFrameItem(first, target, share)
            if (share == 1f || abs(item - first) > last - first + 1) {
                scope.snapToItem(item, -center)
            } else {
                val estimate = scope.calculateDistanceTo(target, -center)
                scrollBy((estimate * share).coerceIn(-viewportHeight, viewportHeight))
            }
            val content = searchVisibleBlock(
                scope.firstVisibleItemIndex, scope.lastVisibleItemIndex, target, hasBlock
            )
            if (content != null) scope.snapToItem(content, -center)
        }
        if (animated) {
            animate(0f, 1f, animationSpec = searchScrollSpec) { value, _ -> advance(value) }
        } else {
            advance(1f)
        }
        // A cold layout or a skipped final frame can leave the target unmeasured.
        // Resolve its actual line once coordinates arrive, without a second spring.
        repeat(4) {
            if (landed) return@scroll
            withFrameNanos { }
            lineOffset()?.let {
                scrollBy(nativeVerticalCenteredScrollDelta(it, viewportHeight))
                landed = true
            }
        }
    }
    return landed
}
