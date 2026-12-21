package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
fun ReaderMinimalSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onValueChangeStarted: (() -> Unit)? = null,
    onValueChangeFinished: (() -> Unit)? = null,
    activeColor: Color? = null,
    inactiveColor: Color? = null,
    thumbColor: Color? = null,
    markerValue: Float? = null,
    markerColor: Color? = null,
    dotFractions: List<Float> = emptyList(),
    progress: (() -> Float)? = null,
    useTouchSlop: Boolean = false,
    pipOutline: Color? = null,
) {
    var widthPx by remember { mutableFloatStateOf(0f) }
    var dragValue by remember { mutableStateOf<Float?>(null) }
    val rangeStart = valueRange.start
    val rangeEnd = valueRange.endInclusive

    fun valueForOffset(offsetX: Float): Float {
        if (widthPx <= 0f || rangeEnd <= rangeStart) return value.coerceIn(rangeStart, rangeEnd)
        val fraction = (offsetX / widthPx).coerceIn(0f, 1f)
        return rangeStart + (rangeEnd - rangeStart) * fraction
    }

    val inputModifier = if (progress != null) {
        Modifier.semantics { progressBarRangeInfo = ProgressBarRangeInfo(progress(), 0f..1f) }
    } else if (enabled) {
        Modifier.pointerInput(rangeStart, rangeEnd, useTouchSlop) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var gestureStarted = false
                var dragging = !useTouchSlop

                fun updateValue(offsetX: Float) {
                    val nextValue = valueForOffset(offsetX)
                    dragValue = nextValue
                    onValueChange(nextValue)
                }

                try {
                    onValueChangeStarted?.invoke()
                    gestureStarted = true
                    updateValue(down.position.x)
                    down.consume()

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed) break
                        if (!dragging && kotlin.math.abs(change.position.x - down.position.x) > viewConfiguration.touchSlop) {
                            dragging = true
                        }
                        if (dragging) updateValue(change.position.x)
                        change.consume()
                    }
                } finally {
                    if (gestureStarted) {
                        onValueChangeFinished?.invoke()
                    }
                    dragValue = null
                }
            }
        }
    } else {
        Modifier
    }

    val effectiveActiveColor = activeColor ?: MaterialTheme.colorScheme.primary
    val effectiveInactiveColor = inactiveColor ?: MaterialTheme.colorScheme.surfaceVariant
    val effectiveThumbColor = thumbColor ?: MaterialTheme.colorScheme.primary
    val effectiveMarkerColor = markerColor ?: effectiveActiveColor
    val markerFraction = readerMinimalSliderMarkerFraction(markerValue, valueRange)
    val disabledAlpha = if (enabled || progress != null) 1f else 0.38f

    Box(
        modifier = modifier
            .height(24.dp)
            .onSizeChanged { widthPx = it.width.toFloat() }
            .then(inputModifier)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val range = rangeEnd - rangeStart
            val displayValue = dragValue ?: value
            val fraction = progress?.invoke()?.coerceIn(0f, 1f) ?: if (range > 0f) {
                ((displayValue.coerceIn(rangeStart, rangeEnd) - rangeStart) / range).coerceIn(0f, 1f)
            } else {
                0f
            }
            val trackHeight = (if (pipOutline == null) 4.dp else 2.dp).toPx()
            val thumbRadius = 7.dp.toPx()
            val centerY = size.height / 2f
            val cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            val activeWidth = size.width * fraction

            drawRoundRect(
                color = effectiveInactiveColor.copy(alpha = effectiveInactiveColor.alpha * disabledAlpha),
                topLeft = Offset(0f, centerY - trackHeight / 2f),
                size = Size(size.width, trackHeight),
                cornerRadius = cornerRadius
            )
            drawRoundRect(
                color = effectiveActiveColor.copy(alpha = effectiveActiveColor.alpha * disabledAlpha),
                topLeft = Offset(0f, centerY - trackHeight / 2f),
                size = Size(activeWidth, trackHeight),
                cornerRadius = cornerRadius
            )

            if (progress != null) return@Canvas
            markerFraction?.let { fraction ->
                val markerWidth = 2.dp.toPx()
                val markerHeight = 12.dp.toPx()
                val markerX = if (size.width <= markerWidth) {
                    size.width / 2f
                } else {
                    (size.width * fraction).coerceIn(markerWidth / 2f, size.width - markerWidth / 2f)
                }
                drawRoundRect(
                    color = effectiveMarkerColor.copy(alpha = effectiveMarkerColor.alpha * disabledAlpha),
                    topLeft = Offset(markerX - markerWidth / 2f, centerY - markerHeight / 2f),
                    size = Size(markerWidth, markerHeight),
                    cornerRadius = CornerRadius(markerWidth / 2f, markerWidth / 2f)
                )
            }

            val dotRadius = 2.dp.toPx()
            for (position in dotFractions) {
                val x = (size.width * position).coerceIn(0f, size.width)
                val center = Offset(x, centerY)
                if (pipOutline != null) drawCircle(pipOutline, dotRadius + 1.dp.toPx(), center)
                drawCircle(effectiveMarkerColor, dotRadius, center)
            }

            val thumbCenterX = if (size.width <= thumbRadius * 2f) {
                size.width / 2f
            } else {
                activeWidth.coerceIn(thumbRadius, size.width - thumbRadius)
            }
            drawCircle(
                color = effectiveThumbColor.copy(alpha = effectiveThumbColor.alpha * disabledAlpha),
                radius = thumbRadius,
                center = Offset(thumbCenterX, centerY)
            )
        }
    }
}

internal fun readerMinimalSliderMarkerFraction(
    markerValue: Float?,
    valueRange: ClosedFloatingPointRange<Float>
): Float? {
    val marker = markerValue ?: return null
    val rangeStart = valueRange.start
    val rangeEnd = valueRange.endInclusive
    if (rangeEnd <= rangeStart) return null

    return ((marker.coerceIn(rangeStart, rangeEnd) - rangeStart) / (rangeEnd - rangeStart))
        .coerceIn(0f, 1f)
}
