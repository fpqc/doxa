package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.magnifier
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp

/** One owner per reader pane. Releasing a pointer drops its entire drag, including any edge scroll. */
internal class SelectionHandleDrags {
    var current by mutableStateOf<Drag?>(null)
        private set
    val dragging: Boolean get() = current != null

    inline fun drag(handle: SelectionHandle, block: (Drag) -> Unit) {
        val drag = Drag(handle)
        current = drag
        try {
            block(drag)
        } finally {
            if (current === drag) current = null
        }
    }

    // The list may have scrolled and yielded a frame after this finger lifted.
    inline fun afterScroll(drag: Drag, resolve: (Offset, SelectionHandle) -> SelectionHandle) {
        if (current === drag) drag.retarget(resolve)
    }

    class Drag(initial: SelectionHandle) {
        var handle by mutableStateOf(initial)
            private set
        var center by mutableStateOf(Offset.Unspecified)
            private set
        var scrollDelta = 0f
            private set
        private var windowTarget = Offset.Unspecified

        inline fun move(
            anchor: Offset, target: Offset, delta: Float,
            resolve: (Offset, SelectionHandle) -> SelectionHandle
        ) {
            center = anchor
            scrollDelta = delta
            windowTarget = target
            retarget(resolve)
        }

        inline fun retarget(resolve: (Offset, SelectionHandle) -> SelectionHandle) {
            if (windowTarget.isSpecified) handle = resolve(windowTarget, handle)
        }
    }

    // Only opening and closing the lens affect composition. The lens reads motion directly.
    private val showMagnifier by derivedStateOf(structuralEqualityPolicy()) { current?.center?.isSpecified == true }

    fun magnifierModifier(): Modifier = if (!showMagnifier) Modifier else Modifier.magnifier(
        sourceCenter = { current?.center ?: Offset.Unspecified },
        zoom = 1.5f,
        size = DpSize(140.dp, 48.dp),
        cornerRadius = 24.dp,
        elevation = 4.dp
    )
}

internal suspend inline fun AwaitPointerEventScope.trackSelectionHandle(
    drags: SelectionHandleDrags,
    handle: SelectionHandle,
    exclusive: Boolean = false,
    onDown: (Offset) -> Unit = {},
    onMove: (SelectionHandleDrags.Drag, Offset) -> Unit
) {
    val down = awaitFirstDown()
    down.consume()
    // Vertical scrolling keeps the first pointer. Paginated handles can hand off.
    if (exclusive && drags.dragging) {
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            change.consume()
            if (!change.pressed) break
        }
        return
    }
    drags.drag(handle) { drag ->
        onDown(down.position)
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            change.consume()
            if (!change.pressed) break
            if (drags.current === drag) onMove(drag, change.position)
        }
    }
}
