/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
// PdfVerticalReader.kt
@file:Suppress("COMPOSE_APPLIER_CALL_MISMATCH", "VariableNeverRead")

package io.github.fpqc.doxa.pdf

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun BoxScope.VerticalScrollbar(
    camera: PdfVerticalCamera,
    state: VerticalPdfReaderState,
    totalPages: Int,
    headerHeight: Dp,
    footerHeight: Dp,
    fullPagePositions: List<PdfVerticalPagePosition>,
    isDarkMode: Boolean,
    density: Density,
    scope: CoroutineScope,
) = with(camera) {
    val activity = remember(camera) { ScrollbarActivity() }
    val scrollbarAlpha = activity.alpha(camera)
    val isDraggingScrollbar = activity.dragging
    val activeThemeColor = if (isDarkMode) Color(0xFF1976D2) else Color(0xFF4285F4)
    val scrollbarIdleColor = if (isDarkMode) Color.Gray else Color.DarkGray
    val barColor by animateColorAsState(
        targetValue = if (isDraggingScrollbar) activeThemeColor else scrollbarIdleColor,
        label = "barColor"
    )

    val barWidth by animateDpAsState(if (isDraggingScrollbar) 8.dp else 4.dp, label = "barWidth")
    val scrollbarActiveHeight = 60.dp
    val barHeight by animateDpAsState(
        if (isDraggingScrollbar) scrollbarActiveHeight else 40.dp, label = "barHeight",
    )
    val barCornerRadius = 100.dp

    var scrollbarTrackHeight by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .align(Alignment.TopEnd)
            .fillMaxHeight()
            .padding(top = headerHeight + 12.dp, bottom = footerHeight + 12.dp)
            .width(48.dp)
            .onGloballyPositioned { coordinates ->
                scrollbarTrackHeight = coordinates.size.height.toFloat()
            }) {
        val thumbHeightPx = with(density) { barHeight.toPx() }
        val effectiveTrackHeight = if (scrollbarTrackHeight > 0f) scrollbarTrackHeight
        else (screenHeight - headerHeightPx - footerHeightPx)

        val availableSpace = (effectiveTrackHeight - thumbHeightPx).coerceAtLeast(0f)

        Box(modifier = Modifier
            // Read the high-frequency camera state in the placement phase. Reading panY
            // while composing this parent previously invalidated the whole reader for every
            // scroll pixel, even though the document itself uses a graphics layer.
            .offset {
                val zoomedHeight = totalDocHeight * cameraZoom
                val minimumY = (
                    screenHeight - footerHeightPx - zoomedHeight
                ).coerceAtMost(headerHeightPx)
                val range = headerHeightPx - minimumY
                val progress = if (abs(range) < 1f) {
                    0f
                } else {
                    ((headerHeightPx - cameraPanY) / abs(range)).coerceIn(0f, 1f)
                }
                IntOffset(
                    x = 0,
                    y = (availableSpace * progress).coerceIn(0f, availableSpace).toInt(),
                )
            }
            .align(Alignment.TopEnd)
            .wrapContentSize(align = Alignment.CenterEnd, unbounded = true)
            .padding(end = 4.dp)
            .alpha(scrollbarAlpha)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ScrollbarPage(state, totalPages, isDraggingScrollbar, activeThemeColor)
                Box(
                    contentAlignment = Alignment.CenterEnd,
                    modifier = Modifier
                        .height(barHeight)
                        .width(48.dp)
                        .pointerInput(camera, scrollbarTrackHeight, totalDocHeight, screenHeight, fullPagePositions) {
                            val thumb = scrollbarActiveHeight.toPx()
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                try {
                                    takeOverFling()
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) { panYAnimatable.stop() }
                                    activity.dragging = true
                                    isInteracting = true
                                    activity.touch()
                                    down.consume()
                                    while (true) {
                                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) break
                                        val delta = change.position.y - change.previousPosition.y
                                        if (delta == 0f) continue
                                        change.consume()
                                        dragThumb(delta, scrollbarTrackHeight, thumb, scope)
                                        activity.touch()
                                    }
                                } finally {
                                    activity.dragging = false
                                    isInteracting = false
                                    activity.touch()
                                }
                            }
                        }) {
                    Box(
                        modifier = Modifier
                            .size(width = barWidth, height = barHeight)
                            .background(
                                color = barColor, shape = RoundedCornerShape(barCornerRadius)
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.ScrollbarPage(
    state: VerticalPdfReaderState, totalPages: Int, isDraggingScrollbar: Boolean, activeThemeColor: Color,
) {
    val safeCurrentPage = if (totalPages > 0) state.currentPage.coerceIn(0, totalPages - 1) else 0
    AnimatedVisibility(
        visible = isDraggingScrollbar && totalPages > 0,
        enter = fadeIn() + androidx.compose.animation.slideInHorizontally {
            it / 2
        },
        exit = fadeOut() + androidx.compose.animation.slideOutHorizontally {
            it / 2
        }) {
        Surface(
            shape = androidx.compose.foundation.shape.CircleShape,
            color = activeThemeColor,
            shadowElevation = 4.dp,
            modifier = Modifier.padding(end = 12.dp)
        ) {
            Text(
                text = "${safeCurrentPage + 1}/$totalPages",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 16.sp, fontWeight = FontWeight.Bold
                ),
                color = Color.White,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

private fun PdfVerticalCamera.dragThumb(delta: Float, trackHeight: Float, thumb: Float, scope: CoroutineScope) {
    val maximum = headerHeightPx
    val minimum = (screenHeight - footerHeightPx - totalDocHeight * cameraZoom).coerceAtMost(maximum)
    val track = if (trackHeight > 0f) trackHeight else screenHeight - headerHeightPx - footerHeightPx
    val fraction = delta / (track - thumb).coerceAtLeast(1f)
    val clampedTargetPanY = (cameraPanY - fraction * (maximum - minimum)).coerceIn(minimum, maximum)
    cameraEpoch = nextPdfVerticalCameraEpoch(cameraEpoch)
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
        panYAnimatable.stop()
        panYAnimatable.snapTo(clampedTargetPanY)
    }
    commitRenderedCamera(cameraZoom, cameraPanX, clampedTargetPanY)
}

private class ScrollbarActivity {
    var dragging by mutableStateOf(false)
    private var lastTouch by mutableLongStateOf(0L)

    fun touch() { lastTouch = android.os.SystemClock.elapsedRealtime() }

    @Composable
    fun alpha(camera: PdfVerticalCamera): Float {
        var visible by remember(this) { mutableStateOf(false) }
        LaunchedEffect(camera) {
            var previous = camera.cameraPanY
            snapshotFlow { camera.cameraPanY }.collect { current ->
                if (abs(current - previous) > 1f) touch()
                previous = current
            }
        }
        LaunchedEffect(this, lastTouch, dragging) {
            if (dragging || lastTouch > 0L) visible = true
            if (!dragging && lastTouch > 0L) {
                delay(5000)
                visible = false
            }
        }
        return androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (visible) 1f else 0f,
            animationSpec = tween(durationMillis = 300),
            label = "scrollbarAlpha",
        ).value
    }
}
