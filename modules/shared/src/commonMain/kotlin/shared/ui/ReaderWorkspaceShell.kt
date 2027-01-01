package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import io.github.fpqc.doxa.shared.reader.logSharedReaderDiagnostic

private const val ReaderChromeTapLogTag = "EpistemePdfChromeTap"

internal fun Modifier.readerChromeTapTogglePointerInput(
    onTap: () -> Unit
): Modifier {
    return pointerInput(onTap) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
            val pointerId = down.id
            val start = down.position
            val touchSlop = viewConfiguration.touchSlop
            var moved = false
            var consumed = down.isConsumed
            var consumedLogged = down.isConsumed
            logReaderChromeTap {
                "shell_tap_down x=${start.x} y=${start.y} downConsumed=${down.isConsumed}"
            }
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                val change = event.changes.firstOrNull { it.id == pointerId }
                    ?: run {
                        logReaderChromeTap {
                            "shell_tap_cancel reason=pointer_lost moved=$moved consumed=$consumed"
                        }
                        return@awaitEachGesture
                    }
                if (!consumedLogged && change.isConsumed) {
                    consumedLogged = true
                    logReaderChromeTap {
                        "shell_tap_consumed x=${change.position.x} y=${change.position.y} eventType=${event.type}"
                    }
                }
                consumed = consumed || change.isConsumed
                if (!moved && (change.position - start).getDistance() > touchSlop) {
                    moved = true
                    logReaderChromeTap {
                        "shell_tap_moved x=${change.position.x} y=${change.position.y} touchSlop=$touchSlop"
                    }
                }
                if (change.changedToUp() || !change.pressed) {
                    val willToggle = !moved && !consumed
                    logReaderChromeTap {
                        "shell_tap_up x=${change.position.x} y=${change.position.y} " +
                            "moved=$moved consumed=$consumed willToggle=$willToggle"
                    }
                    if (willToggle) {
                        onTap()
                    }
                    return@awaitEachGesture
                }
            }
        }
    }
}

internal fun Modifier.readerHorizontalTapPointerInput(
    onTap: (horizontalFraction: Float, touchY: Float) -> Unit
): Modifier {
    return readerHorizontalTapPointerInputWithPosition { horizontalPosition, touchY, width ->
        onTap((horizontalPosition / width.coerceAtLeast(1)).coerceIn(0f, 1f), touchY)
    }
}

private fun Modifier.readerHorizontalTapPointerInputWithPosition(
    onTap: (horizontalPosition: Float, touchY: Float, width: Int) -> Unit
): Modifier {
    return pointerInput(onTap) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
            val pointerId = down.id
            val start = down.position
            val touchSlop = viewConfiguration.touchSlop
            var moved = false
            var consumed = down.isConsumed
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                val change = event.changes.firstOrNull { it.id == pointerId }
                    ?: return@awaitEachGesture
                consumed = consumed || change.isConsumed
                if (!moved && (change.position - start).getDistance() > touchSlop) moved = true
                if (change.changedToUp() || !change.pressed) {
                    if (!moved && !consumed) onTap(change.position.x, change.position.y, size.width)
                    return@awaitEachGesture
                }
            }
        }
    }
}

private fun logReaderChromeTap(message: () -> String) {
    logSharedReaderDiagnostic(ReaderChromeTapLogTag, message)
}
