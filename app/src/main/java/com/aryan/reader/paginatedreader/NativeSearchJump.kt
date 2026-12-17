package com.aryan.reader.paginatedreader

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import kotlinx.coroutines.CompletableDeferred
import kotlin.math.abs

/** A fresh identity even when two requests point at the same word. */
internal class NativeSearchJump(val target: Locator) {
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
