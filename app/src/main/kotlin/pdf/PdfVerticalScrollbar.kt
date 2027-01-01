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
    var isDraggingScrollbar by remember { mutableStateOf(false) }
    var scrollbarVisible by remember { mutableStateOf(false) }
    var lastScrollInteraction by remember { mutableLongStateOf(0L) }

    LaunchedEffect(Unit) {
        var previousValue = cameraPanY
        snapshotFlow { cameraPanY }.collect { newValue ->
            if (abs(newValue - previousValue) > 1f) {
                lastScrollInteraction = System.currentTimeMillis()
            }
            previousValue = newValue
        }
    }

    LaunchedEffect(lastScrollInteraction, isDraggingScrollbar) {
        if (isDraggingScrollbar) {
            scrollbarVisible = true
        } else {
            if (lastScrollInteraction > 0L) {
                scrollbarVisible = true
                delay(5000)
                scrollbarVisible = false
            }
        }
    }

    val scrollbarAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (scrollbarVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 300),
        label = "scrollbarAlpha"
    )
    val safeCurrentPage = if (totalPages > 0) state.currentPage.coerceIn(0, totalPages - 1) else 0

    val samsungBlue = Color(0xFF4285F4)
    val samsungBlueDark = Color(0xFF1976D2)
    val activeThemeColor = if (isDarkMode) samsungBlueDark else samsungBlue
    val scrollbarIdleColor = if (isDarkMode) Color.Gray else Color.DarkGray

    val barColor by animateColorAsState(
        targetValue = if (isDraggingScrollbar) activeThemeColor else scrollbarIdleColor,
        label = "barColor"
    )

    val scrollbarIdleWidth = 4.dp
    val scrollbarActiveWidth = 8.dp
    val barWidth by animateDpAsState(
        targetValue = if (isDraggingScrollbar) scrollbarActiveWidth
        else scrollbarIdleWidth, label = "barWidth"
    )

    val scrollbarIdleHeight = 40.dp
    val scrollbarActiveHeight = 60.dp
    val barHeight by animateDpAsState(
        targetValue = if (isDraggingScrollbar) scrollbarActiveHeight
        else scrollbarIdleHeight, label = "barHeight"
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

                Box(
                    contentAlignment = Alignment.CenterEnd,
                    modifier = Modifier
                        .height(barHeight)
                        .width(48.dp)
                        .onGloballyPositioned {}
                        .pointerInput(
                            scrollbarTrackHeight, totalDocHeight, screenHeight, fullPagePositions
                        ) {
                            awaitEachGesture {
                                val down = awaitFirstDown(
                                    requireUnconsumed = false
                                )

                                try {
                                    verticalFlingJob?.cancel()
                                    verticalFlingJob = null
                                    cameraEpoch = nextPdfVerticalCameraEpoch(cameraEpoch)
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        panYAnimatable.stop()
                                    }
                                    isDraggingScrollbar = true
                                    isInteracting = true
                                    lastScrollInteraction = System.currentTimeMillis()
                                    down.consume()

                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull {
                                            it.id == down.id
                                        }

                                        if (change == null || !change.pressed) {
                                            break
                                        }

                                        val deltaY =
                                            change.position.y - change.previousPosition.y

                                        if (deltaY != 0f) {
                                            change.consume()

                                            val currentZoom = cameraZoom
                                            val zoomedDocHeight = totalDocHeight * currentZoom

                                            // Re-calculate bounds exactly as
                                            // the main logic does
                                            val maxS = headerHeightPx
                                            val minS =
                                                (screenHeight - footerHeightPx - zoomedDocHeight).coerceAtMost(
                                                    maxS
                                                )

                                            // Calculate total scrollable track
                                            // space
                                            val trackH =
                                                if (scrollbarTrackHeight > 0f) scrollbarTrackHeight
                                                else (screenHeight - headerHeightPx - footerHeightPx)
                                            val thumbH = scrollbarActiveHeight.toPx()
                                            val trackSpace = (trackH - thumbH).coerceAtLeast(1f)

                                            // Calculate raw delta
                                            val dragFraction = deltaY / trackSpace
                                            val totalRange = maxS - minS // This is
                                            // negative,
                                            // e.g. -5000
                                            val scrollDelta = dragFraction * abs(totalRange)

                                            // Apply delta
                                            val rawTargetPanY =
                                                (cameraPanY - scrollDelta)

                                            // FORCE CLAMP: Ensure we never set
                                            // a value outside bounds
                                            // This prevents the "Gap" where the
                                            // scrollbar pushes past the footer
                                            val clampedTargetPanY = rawTargetPanY.coerceIn(
                                                minS, maxS
                                            )

                                            cameraEpoch = nextPdfVerticalCameraEpoch(cameraEpoch)
                                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                                panYAnimatable.stop()
                                                panYAnimatable.snapTo(clampedTargetPanY)
                                            }
                                            commitRenderedCamera(
                                                cameraZoom,
                                                cameraPanX,
                                                clampedTargetPanY,
                                            )

                                            lastScrollInteraction = System.currentTimeMillis()
                                        }
                                    }
                                } finally {
                                    isDraggingScrollbar = false
                                    isInteracting = false
                                    lastScrollInteraction = System.currentTimeMillis()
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
