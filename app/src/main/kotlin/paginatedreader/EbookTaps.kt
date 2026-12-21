package io.github.fpqc.doxa.paginatedreader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.platform.ViewConfiguration
import io.github.fpqc.doxa.epubreader.EbookGestureSettings
import io.github.fpqc.doxa.epubreader.rememberEbookGestureSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun rememberEbookTaps(onTap: (Offset?) -> Unit): EbookTaps {
    val latest = rememberUpdatedState(onTap)
    val settings = rememberEbookGestureSettings()
    // Long-lived text and link handlers share this instance across preference changes.
    return remember(settings) { EbookTaps(settings) { latest.value(it) } }
}

/** Only ordinary page taps reach this callback. Links, annotations and selection keep priority. */
internal class EbookTaps(private val options: State<EbookGestureSettings>, private val controls: (Offset?) -> Unit) {
    val settings get() = options.value
    private var centerTap: (() -> Unit)? = null

    fun down(handler: (() -> Unit)?) {
        centerTap = handler
    }

    fun tap(local: Offset?) {
        val center = centerTap
        centerTap = null
        if (center == null) controls(local) else center()
    }

    fun showControls() = controls(null)
}

/** Lives with one zoomable viewport. Leaving that viewport cancels its pending single tap. */
internal class CenterTapGesture(private val scope: CoroutineScope) {
    private var pending: Job? = null
    private var first = Offset.Zero
    private var firstUp = 0L

    fun begin(
        taps: EbookTaps,
        down: PointerInputChange,
        width: Int,
        config: ViewConfiguration,
        toggle: (Offset) -> Unit
    ) {
        val point = down.position
        val center = point.x in width * .25f..width * .75f
        val settings = taps.settings
        if (!settings.doubleTap) {
            taps.down(if (center) taps::showControls else null)
            return
        }
        val timeout = settings.timeout(config)
        val second = pending?.isActive == true &&
            down.uptimeMillis - firstUp in config.doubleTapMinTimeMillis..timeout &&
            (point - first).getDistance() <= config.touchSlop * 4
        pending?.cancel()
        if (!center) {
            taps.down(null)
            return
        }
        taps.down {
            if (second) {
                toggle(point)
            } else {
                first = point
                pending = scope.launch {
                    delay(timeout)
                    taps.showControls()
                }
            }
        }
    }

    fun cancel() {
        pending?.cancel()
        pending = null
    }

    fun up(time: Long) {
        firstUp = time
    }
}
