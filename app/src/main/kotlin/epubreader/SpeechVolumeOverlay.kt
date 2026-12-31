package io.github.fpqc.doxa.epubreader

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun Modifier.speechVolumeOverlay(playing: Boolean): Modifier {
    if (!playing) return this
    val root = LocalView.current.rootView
    val scope = rememberCoroutineScope()
    val overlay = remember(root, scope) {
        SpeechVolumeOverlay(scope) {
            if (root.isShown && root.hasWindowFocus()) root.invalidate()
        }
    }
    return onPreviewKeyEvent { overlay.onKey(it.nativeKeyEvent.action, it.nativeKeyEvent.keyCode) }
}

// Android 17 can re-present the frame from when the volume panel appeared between
// sparse highlight updates. Reproduced with a plain View. Keep the window drawing
// through the panel timeout and fade, without advancing speech or consuming keys.
internal class SpeechVolumeOverlay(private val scope: CoroutineScope, private val redraw: () -> Unit) {
    private var pulse: Job? = null

    fun onKey(action: Int, code: Int): Boolean {
        if (action == KeyEvent.ACTION_DOWN &&
            (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN)
        ) {
            pulse?.cancel()
            pulse = scope.launch {
                repeat(120) {
                    redraw()
                    delay(30)
                }
            }
        }
        return false
    }
}
