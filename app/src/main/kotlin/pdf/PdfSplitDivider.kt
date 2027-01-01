package io.github.fpqc.doxa.pdf

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.shared.DefaultPdfSplitDividerFraction
import io.github.fpqc.doxa.shared.MaximumPdfSplitDividerFraction
import io.github.fpqc.doxa.shared.MinimumPdfSplitDividerFraction
import io.github.fpqc.doxa.shared.PdfSplitDividerDragState
import io.github.fpqc.doxa.shared.PdfSplitLayoutPlan
import io.github.fpqc.doxa.shared.PdfSplitOrientation
import io.github.fpqc.doxa.shared.pdfSplitDividerFractionAtAbsolutePosition

private val PdfSplitDividerVisualThickness = 3.dp
private val PdfSplitDividerHandleWidth = 4.dp
private val PdfSplitDividerHandleHeight = 34.dp
private const val PdfSplitDoubleTapTimeoutMillis = 300L

internal class PdfSplitDivider(
    private val plan: PdfSplitLayoutPlan,
    private val thicknessPx: Int,
    private val isRtl: Boolean,
    private val revision: Long,
) {
    private val vertical = plan.orientation == PdfSplitOrientation.VERTICAL
    private val axisSizePx = plan.firstPaneSizePx + plan.secondPaneSizePx + thicknessPx
    private val dividerAbsoluteStartPx = if (vertical && isRtl) plan.secondPaneSizePx else plan.firstPaneSizePx
    var drag by mutableStateOf(PdfSplitDividerDragState(plan.dividerFraction))
        private set

    fun preview(axis: Float) {
        val absolutePointer = dividerAbsoluteStartPx + axis
        drag = drag.preview(pdfSplitDividerFractionAtAbsolutePosition(
            pointerPositionPx = absolutePointer,
            axisSizePx = axisSizePx,
            dividerThicknessPx = thicknessPx,
            isRtl = vertical && isRtl,
        ))
    }

    fun cancel() {
        if (drag.previewFraction != null) drag = drag.cancel()
    }

    fun submit(value: Float, change: (Float, PdfSplitOrientation, Long) -> Unit): Boolean {
        cancel()
        if (!value.isFinite()) return false
        val fraction = value.coerceIn(MinimumPdfSplitDividerFraction, MaximumPdfSplitDividerFraction)
        change(fraction, plan.orientation, revision)
        return true
    }

    @Composable
    fun interaction(onDividerChange: (Float, PdfSplitOrientation, Long) -> Unit): Modifier {
        val change by rememberUpdatedState(onDividerChange)
        val dividerDescription = stringResource(R.string.pdf_split_reader_divider_desc)
        val decrease = stringResource(R.string.pdf_split_reader_divider_decrease)
        val increase = stringResource(R.string.pdf_split_reader_divider_increase)
        val dividerSemanticsModifier = Modifier.semantics {
            contentDescription = dividerDescription
            progressBarRangeInfo = ProgressBarRangeInfo(
                drag.displayedFraction, MinimumPdfSplitDividerFraction..MaximumPdfSplitDividerFraction,
            )
            setProgress { submit(it, change) }
            customActions = listOf(
                CustomAccessibilityAction(decrease) { submit(drag.displayedFraction - 0.05f, change) },
                CustomAccessibilityAction(increase) { submit(drag.displayedFraction + 0.05f, change) },
            )
        }
        val dividerPointerModifier = Modifier.pointerInput(this@PdfSplitDivider) {
            var lastTap: Long? = null
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = true, pass = PointerEventPass.Initial)
                val axis = if (vertical) down.position.x else down.position.y
                if (axis !in 0f..thicknessPx.toFloat()) return@awaitEachGesture
                down.consume()
                val previousTap = lastTap
                lastTap = null
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (pointer.isConsumed) break
                        val moved = (pointer.position - down.position).getDistance()
                        if (drag.previewFraction != null || moved > viewConfiguration.touchSlop) {
                            pointer.consume()
                            preview(if (vertical) pointer.position.x else pointer.position.y)
                        }
                        if (!pointer.pressed) {
                            if (event.type == PointerEventType.Release) {
                                when {
                                    drag.previewFraction != null -> submit(drag.displayedFraction, change)
                                    previousTap != null && down.uptimeMillis - previousTap in 1..PdfSplitDoubleTapTimeoutMillis ->
                                        submit(DefaultPdfSplitDividerFraction, change)
                                    else -> lastTap = down.uptimeMillis
                                }
                            }
                            break
                        }
                    }
                } finally {
                    // Also runs when a resize cancels awaitPointerEvent.
                    this@PdfSplitDivider.cancel()
                }
            }
        }
        return dividerSemanticsModifier.then(dividerPointerModifier)
    }

    @Composable
    fun visual(): Modifier {
        val dividerColor = MaterialTheme.colorScheme.outlineVariant
        val isDragging = drag.previewFraction != null
        val handleColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
        val handleAlpha by animateFloatAsState(
            targetValue = if (isDragging) 1f else 0f,
            animationSpec = spring(dampingRatio = 0.6f),
            label = "splitDividerHandleAlpha",
        )
        return Modifier.drawBehind {
            val strokeWidth = PdfSplitDividerVisualThickness.toPx()
            if (handleAlpha > 0.01f) {
                val handleWidth = PdfSplitDividerHandleWidth.toPx()
                val handleHeight = PdfSplitDividerHandleHeight.toPx()
                val centerY = size.height / 2f
                val centerX = size.width / 2f
                if (vertical) {
                    drawRoundRect(
                        color = handleColor.copy(alpha = handleAlpha),
                        topLeft = Offset(centerX - handleWidth / 2f, centerY - handleHeight / 2f),
                        size = Size(handleWidth, handleHeight),
                        cornerRadius = CornerRadius(handleWidth / 2f),
                    )
                } else {
                    drawRoundRect(
                        color = handleColor.copy(alpha = handleAlpha),
                        topLeft = Offset(centerX - handleHeight / 2f, centerY - handleWidth / 2f),
                        size = Size(handleHeight, handleWidth),
                        cornerRadius = CornerRadius(handleWidth / 2f),
                    )
                }
            }
            if (vertical) {
                drawLine(
                    color = dividerColor,
                    start = Offset(size.width / 2f, 0f),
                    end = Offset(size.width / 2f, size.height),
                    strokeWidth = strokeWidth,
                )
            } else {
                drawLine(
                    color = dividerColor,
                    start = Offset(0f, size.height / 2f),
                    end = Offset(size.width, size.height / 2f),
                    strokeWidth = strokeWidth,
                )
            }
        }
    }
}
