package io.github.fpqc.doxa.paginatedreader

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal fun Modifier.verticalEbookZoom(list: LazyListState, taps: EbookTaps? = null): Modifier {
    val scope = rememberCoroutineScope()
    return ebookZoom(true, verticalList = list, taps = taps) { dy ->
        scope.launch { list.animateScrollBy(-dy) }
    }
}

/** The host forgets the transform when the spread leaves reading mode or the list scrolls. */
@Composable
internal fun Modifier.ebookZoom(
    enabled: Boolean,
    verticalList: LazyListState? = null,
    taps: EbookTaps? = null,
    onEdgeSwipe: (Float) -> Unit
): Modifier {
    if (!enabled) return this
    val vertical = verticalList != null
    val swipe by rememberUpdatedState(onEdgeSwipe)
    var scale by remember { mutableStateOf(1f) }
    var translation by remember { mutableStateOf(Offset.Zero) }
    val scope = rememberCoroutineScope()
    val gesture = remember(scope, taps?.settings) { CenterTapGesture(scope) }
    DisposableEffect(gesture) { onDispose { gesture.cancel() } }
    // Removing a pointer node on the first scroll delta cancels LazyColumn's active drag.
    // Reset the transform in place and keep the gesture chain stable until up.
    var animation by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(verticalList) {
        if (verticalList == null) return@LaunchedEffect
        snapshotFlow { verticalList.isScrollInProgress }.collect { scrolling ->
            if (scrolling) {
                animation?.cancel()
                gesture.cancel()
                scale = 1f
                translation = Offset.Zero
            }
        }
    }
    return clipToBounds().pointerInput(vertical, taps, gesture) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            animation?.cancel()
            if (taps != null) gesture.begin(taps, down, size.width, viewConfiguration) { focus ->
                val start = scale
                val origin = translation
                val end = if (start > 1f) 1f else 2.5f
                val target = if (end == 1f) Offset.Zero else focus * (1f - end)
                animation = scope.launch {
                    animate(0f, 1f, animationSpec = tween(300)) { fraction, _ ->
                        scale = start + (end - start) * fraction
                        translation = origin + (target - origin) * fraction
                    }
                }
            }
            var pinching = false
            var dragging = false
            var overflow = 0f
            val slop = viewConfiguration.touchSlop
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val finger = event.changes.first()
                if (!finger.pressed) gesture.up(finger.uptimeMillis)
                val multi = event.changes.count { it.pressed } >= 2
                pinching = pinching || multi
                val distance = finger.position - down.position
                val startDrag = !pinching && !dragging && scale > 1f &&
                    finger.pressed && distance.getDistance() > slop
                dragging = dragging || startDrag
                if (multi || (dragging && !pinching && finger.pressed)) {
                    val focus = event.calculateCentroid(useCurrent = false)
                    if (focus.isSpecified) {
                        val next = (scale * event.calculateZoom()).coerceIn(1f, 5f)
                        val pan = if (startDrag) distance else event.calculatePan()
                        // Keep the same point on the page under the moving fingers.
                        val moved = focus + pan - (focus - translation) * (next / scale)
                        translation = Offset(
                            moved.x.coerceIn(size.width * (1f - next), 0f),
                            moved.y.coerceIn(size.height * (1f - next), 0f)
                        )
                        scale = next
                        val excess = if (vertical) moved.y - translation.y else moved.x - translation.x
                        val delta = if (vertical) pan.y else pan.x
                        if (delta != 0f) overflow = if (excess * overflow > 0f) overflow + excess else excess
                    }
                }
                // Keep the trailing finger of a pinch from starting a page turn.
                if (pinching || dragging) event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
            if (!pinching && abs(overflow) > 2 * slop) swipe(overflow)
        }
    }.graphicsLayer {
        transformOrigin = TransformOrigin(0f, 0f)
        scaleX = scale
        scaleY = scale
        translationX = translation.x
        translationY = translation.y
    }
}
