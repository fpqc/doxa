package io.github.fpqc.doxa.pdf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import io.github.fpqc.doxa.shared.pdf.resolveSharedPdfBarDropX
import io.github.fpqc.doxa.shared.pdf.resolveSharedPdfDockSnapLocation
import io.github.fpqc.doxa.shared.pdf.resolveSharedPdfSideWheelClearOfBarBand
import io.github.fpqc.doxa.shared.pdf.resolveSharedPdfSideWheelDropY
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** One per dock per pane. Only the settled slot and offset are saved across recreation. */
internal class PdfDockMotion(initial: DockLocation, initialOffset: Offset) {
    private val slot = mutableStateOf(
        if (initial == DockLocation.FLOATING && initialOffset == Offset.Zero) DockLocation.BOTTOM else initial
    )
    private val position = mutableStateOf(initialOffset)
    private val active = mutableStateOf(false)
    private val contact = mutableStateOf<DockLocation?>(null)
    private val translation = Animatable(Offset.Zero, Offset.VectorConverter)
    private var motion: Job? = null

    // Last settled root-space bounds. Only the other dock's release handler
    // samples these, so layout callbacks need no Compose state writes.
    var measuredRect: Rect? = null

    val location: State<DockLocation> = slot
    val offset: State<Offset> = position
    val dragging: State<Boolean> = active
    val preview: State<DockLocation?> = contact
    val glide = translation.asState()

    private var settled = initialOffset

    fun cancelDrag() {
        if (!active.value) return
        position.value = settled
        active.value = false
        contact.value = null
    }

    fun begin(start: Offset) {
        // Let a hidden glide finish. Canceling the drag can then restore it without
        // freezing a nonzero translation halfway through its animation.
        if (!active.value) settled = position.value
        active.value = true
        contact.value = null
        position.value = start
    }

    fun dragBy(amount: Offset, width: Float, height: Float, size: IntSize) {
        val next = position.value + amount
        position.value = next
        contact.value = resolveSharedPdfDockSnapLocation(
            next.x, next.y, width, height,
            dockWidthPx = size.width.toFloat(), dockHeightPx = size.height.toFloat(),
        )
    }

    fun dropTarget(textBottomThreshold: Float? = null): DockLocation {
        val edge = contact.value ?: return DockLocation.FLOATING
        if (textBottomThreshold == null || edge == DockLocation.LEFT || edge == DockLocation.RIGHT) return edge
        return when {
            position.value.y < 150f -> DockLocation.TOP
            position.value.y > textBottomThreshold -> DockLocation.BOTTOM
            else -> DockLocation.FLOATING
        }
    }

    /** A drag hides the old translation. A wheel nudged by its neighbor is still moving visibly. */
    fun settle(scope: CoroutineScope, target: DockLocation, docked: Offset) {
        val from = if (active.value) position.value else position.value + translation.value
        motion?.cancel()
        active.value = false
        contact.value = null
        slot.value = target
        position.value = docked
        motion = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            translation.snapTo(from - docked)
            translation.animateTo(Offset.Zero, tween(durationMillis = 300))
        }
    }
}

/** Geometry sampled once on release. The text and pen bars have different resting insets. */
internal class PdfDockDrop(
    private val width: Float,
    private val height: Float,
    private val barHeight: Float,
    private val bottomY: Float,
    private val wheelWidth: Float,
    private val wheelHeight: Float,
    private val top: Float,
    private val bottom: Float,
    private val gap: Float,
) {
    private fun wheelX(edge: DockLocation) = if (edge == DockLocation.RIGHT) width - wheelWidth else 0f

    fun place(
        target: DockLocation,
        from: Offset,
        size: IntSize,
        other: Rect?,
        otherIsWheel: Boolean,
    ): Offset = when (target) {
        DockLocation.TOP -> Offset.Zero
        DockLocation.BOTTOM -> Offset(0f, bottomY)
        DockLocation.LEFT, DockLocation.RIGHT -> {
            val x = wheelX(target)
            Offset(x, resolveSharedPdfSideWheelDropY(
                proposedY = from.y, ownLeftPx = x, ownWidthPx = wheelWidth, ownHeightPx = wheelHeight,
                edgeTopPx = top, edgeBottomPx = bottom, gapPx = gap, other = other,
            ))
        }
        DockLocation.FLOATING -> Offset(
            resolveSharedPdfBarDropX(
                proposedX = from.x.coerceIn(0f, (width - 100f).coerceAtLeast(0f)), ownTopPx = from.y,
                ownWidthPx = size.width.toFloat(), ownHeightPx = size.height.toFloat(),
                rootWidthPx = width, gapPx = gap, sideWheel = if (otherIsWheel) other else null,
            ),
            from.y.coerceIn(0f, (height - barHeight).coerceAtLeast(0f)),
        )
    }

    fun clearWheel(
        edge: DockLocation,
        wheel: PdfDockMotion,
        barTop: Float,
        barBottom: Float,
        scope: CoroutineScope,
    ): Boolean {
        val side = wheel.location.value
        if (edge != DockLocation.TOP && edge != DockLocation.BOTTOM) return false
        if (wheel.dragging.value || (side != DockLocation.LEFT && side != DockLocation.RIGHT)) return false
        val y = wheel.offset.value.y
        val cleared = resolveSharedPdfSideWheelClearOfBarBand(
            wheelY = y, wheelHeightPx = wheelHeight,
            edgeTopPx = top, edgeBottomPx = bottom, gapPx = gap,
            barFromYPx = if (edge == DockLocation.TOP) 0f else barBottom,
            barToYPx = if (edge == DockLocation.TOP) barTop + barHeight else height,
        )
        if (cleared == y) return false
        wheel.settle(scope, side, Offset(wheelX(side), cleared))
        return true
    }
}

internal suspend fun PointerInputScope.detectDockDrag(
    dock: PdfDockMotion,
    start: (Offset) -> Unit,
    drag: (PointerInputChange, Offset) -> Unit,
    end: () -> Unit,
) {
    try {
        if (dock.location.value == DockLocation.FLOATING) {
            detectDragGestures(onDragStart = start, onDrag = drag, onDragEnd = end, onDragCancel = dock::cancelDrag)
        } else {
            detectDragGesturesAfterLongPress(onDragStart = start, onDrag = drag, onDragEnd = end, onDragCancel = dock::cancelDrag)
        }
    } finally {
        // Resizing or unmounting a pane can cancel pointer input between callbacks.
        dock.cancelDrag()
    }
}
