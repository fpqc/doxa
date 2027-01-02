package io.github.fpqc.doxa.shared.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.material3.SliderDefaults
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs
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
import androidx.compose.ui.unit.Dp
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
    pageSlider: Boolean = false,
    pageThumbDiameter: Dp = 16.dp,
    previewIntervalMillis: Int = 200,
) {
    var widthPx by remember { mutableFloatStateOf(0f) }
    var dragValue by remember { mutableStateOf<Float?>(null) }
    val density = LocalDensity.current
    val pips = remember(dotFractions, widthPx, density) {
        SliderPips(dotFractions, widthPx, with(density) { 5.dp.roundToPx().toFloat() })
    }
    val latestPips by rememberUpdatedState(pips)
    val latestValue by rememberUpdatedState(value)
    val changed by rememberUpdatedState(onValueChange)
    val finished by rememberUpdatedState(onValueChangeFinished)
    val started by rememberUpdatedState(onValueChangeStarted)
    var pressed by remember { mutableStateOf(false) }
    val inputModifier = if (progress != null) {
        Modifier.semantics { progressBarRangeInfo = ProgressBarRangeInfo(progress(), 0f..1f) }
    } else if (enabled) {
        val scope = rememberCoroutineScope()
        Modifier.pointerInput(valueRange.start, valueRange.endInclusive, useTouchSlop, previewIntervalMillis) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val marks = latestPips
                val current = readerMinimalSliderMarkerFraction(latestValue, valueRange) ?: 0f
                val thumb = marks.centerFor(current)
                val onThumb = useTouchSlop && abs(down.position.x - thumb) <= 16.dp.toPx()
                var dragging = !onThumb
                var tracking = false

                val previews = if (useTouchSlop) OverviewScrubPreview(scope, previewIntervalMillis) { changed(it) } else null
                fun updateValue(x: Float, time: Long) {
                    val fraction = marks.fractionAt(x, if (useTouchSlop) 15.dp.toPx() else 0f)
                    val next = valueRange.start + (valueRange.endInclusive - valueRange.start) * fraction
                    if (!tracking) {
                        started?.invoke()
                        tracking = true
                    }
                    dragValue = next
                    if (previews == null) changed(next) else previews.move(x / density.density, time, next)
                }

                try {
                    pressed = true
                    down.consume()
                    if (dragging) updateValue(down.position.x, down.uptimeMillis)
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed) break
                        if (abs(change.position.x - down.position.x) >= 13.dp.toPx()) dragging = true
                        if (dragging) updateValue(change.position.x, change.uptimeMillis)
                        change.consume()
                    }
                } finally {
                    pressed = false
                    previews?.finish()
                    if (tracking) finished?.invoke()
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
    val disabledAlpha = if (enabled || progress != null) 1f else 0.38f

    Box(
        modifier = modifier
            .height(if (pageSlider) 48.dp else 24.dp)
            .onSizeChanged { widthPx = it.width.toFloat() }
            .then(inputModifier)
            .then(if (pageSlider && progress == null && enabled) {
                pageSliderSemantics(value, valueRange, started, changed, finished)
            } else Modifier)
    ) {
        if (pageSlider && progress == null) {
            PageTrack(
                value, valueRange, enabled, useTouchSlop, pipOutline, pageThumbDiameter,
                effectiveActiveColor, effectiveInactiveColor, effectiveThumbColor,
                effectiveMarkerColor, pips, pressed, disabledAlpha, dragValue, widthPx,
            )
            return@Box
        }
        MinimalTrack(
            value, progress, useTouchSlop, pipOutline, effectiveActiveColor, effectiveInactiveColor,
            effectiveThumbColor, effectiveMarkerColor, pips, pressed, disabledAlpha, dragValue,
            valueRange.start, valueRange.endInclusive, readerMinimalSliderMarkerFraction(markerValue, valueRange),
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.PageTrack(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    useTouchSlop: Boolean,
    pipOutline: Color?,
    pageThumbDiameter: Dp,
    effectiveActiveColor: Color,
    effectiveInactiveColor: Color,
    effectiveThumbColor: Color,
    effectiveMarkerColor: Color,
    pips: SliderPips,
    pressed: Boolean,
    disabledAlpha: Float,
    dragValue: Float?,
    widthPx: Float,
) {
    // Doxa owns physical hit positions and preview timing. Material only paints the control.
    val fraction = readerMinimalSliderMarkerFraction(dragValue ?: value, valueRange) ?: 0f
    val position = if (useTouchSlop && widthPx > 0f) pips.centerFor(fraction) / widthPx else fraction
    val colors = SliderDefaults.colors(
        activeTrackColor = effectiveActiveColor,
        inactiveTrackColor = effectiveInactiveColor,
        thumbColor = effectiveThumbColor,
    )
    // The track follows physical page coordinates, just like the thumb, pips and taps.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        SliderDefaults.Track(
            sliderState = rememberControlledSliderState(position),
            colors = colors,
            enabled = enabled,
            modifier = Modifier.align(Alignment.Center).height(2.dp),
            thumbTrackGapSize = 0.dp,
            drawStopIndicator = null,
        )
    }
    if (pips.centers.isNotEmpty()) Canvas(Modifier.fillMaxSize()) {
        for (x in pips.centers) {
            val dot = Offset(x, center.y)
            if (pipOutline != null) drawCircle(pipOutline, 3.dp.toPx(), dot)
            drawCircle(effectiveMarkerColor, 2.dp.toPx(), dot)
        }
    }
    // The visible circle follows the same physical coordinate as the bookmark pip.
    // Keep the entire 48 dp row available for seeking, including both track ends.
    Box(
        Modifier.align(Alignment.Center).absoluteOffset {
            IntOffset(((position - 0.5f) * widthPx).roundToInt(), 0)
        }.size(if (pressed) 24.dp else pageThumbDiameter)
            .background(effectiveThumbColor.copy(alpha = effectiveThumbColor.alpha * disabledAlpha), CircleShape)
    )
}

private fun pageSliderSemantics(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    started: (() -> Unit)?,
    changed: (Float) -> Unit,
    finished: (() -> Unit)?,
): Modifier = Modifier.semantics(mergeDescendants = true) {
    val rangeStart = valueRange.start
    val rangeEnd = valueRange.endInclusive
    // Discrete pages for accessibility without drawing a tick for every page.
    val span = (rangeEnd - rangeStart).roundToInt()
    val current = value.coerceIn(valueRange)
    progressBarRangeInfo = ProgressBarRangeInfo(current, valueRange, (span - 1).coerceAtLeast(0))
    setProgress { target ->
        if (!target.isFinite()) return@setProgress false
        val clamped = target.coerceIn(valueRange)
        // With no interior steps Compose sends a small continuous increment.
        val page = when {
            span == 1 && clamped > current -> rangeEnd
            span == 1 && clamped < current -> rangeStart
            else -> clamped.roundToInt().toFloat()
        }
        if (page == current) return@setProgress false
        started?.invoke()
        changed(page)
        finished?.invoke()
        true
    }
}

@Composable
private fun MinimalTrack(
    value: Float,
    progress: (() -> Float)?,
    useTouchSlop: Boolean,
    pipOutline: Color?,
    effectiveActiveColor: Color,
    effectiveInactiveColor: Color,
    effectiveThumbColor: Color,
    effectiveMarkerColor: Color,
    pips: SliderPips,
    pressed: Boolean,
    disabledAlpha: Float,
    dragValue: Float?,
    rangeStart: Float,
    rangeEnd: Float,
    markerFraction: Float?,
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
        val thumbRadius = when {
            pipOutline == null && !useTouchSlop -> 7.dp
            pressed -> 12.dp
            else -> 9.dp
        }.toPx()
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
        for (x in pips.centers) {
            val center = Offset(x, centerY)
            if (pipOutline != null) drawCircle(pipOutline, dotRadius + 1.dp.toPx(), center)
            drawCircle(effectiveMarkerColor, dotRadius, center)
        }

        val thumbCenterX = if (useTouchSlop) {
            pips.centerFor(fraction)
        } else if (size.width <= thumbRadius * 2f) {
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
