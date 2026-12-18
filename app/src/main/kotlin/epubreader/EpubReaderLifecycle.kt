package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Read the active surface at delivery time. A detached viewport owns its own position. */
internal class ReaderLifecycleActions(
    val followsSpeech: Boolean,
    val flush: (String) -> Unit,
    val saveSpeech: suspend (String) -> Unit,
    val locateSpeech: () -> Unit,
    val cancelAutoScrollResume: () -> Unit,
)

internal class ReaderPositionObserver(
    private val scope: CoroutineScope,
    private val current: () -> ReaderLifecycleActions,
) : LifecycleEventObserver {
    private var pendingSpeechSave: Job? = null

    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        val actions = current()
        when (event) {
            Lifecycle.Event.ON_PAUSE -> {
                pendingSpeechSave?.cancel()
                actions.flush("lifecycle_pause")
                if (actions.followsSpeech) {
                    pendingSpeechSave = scope.launch {
                        val latest = current()
                        if (latest.followsSpeech) latest.saveSpeech("lifecycle_pause")
                    }
                }
            }
            // The process may freeze before a suspended speech save completes.
            Lifecycle.Event.ON_STOP -> actions.flush("lifecycle_stop")
            Lifecycle.Event.ON_RESUME -> {
                pendingSpeechSave?.cancel()
                if (actions.followsSpeech) actions.locateSpeech()
            }
            else -> Unit
        }
    }

    fun detach(lifecycle: Lifecycle) {
        lifecycle.removeObserver(this)
        pendingSpeechSave?.cancel()
    }
}

@Composable
internal fun ReaderPositionEffects(lifecycle: Lifecycle, scope: CoroutineScope, actions: ReaderLifecycleActions) {
    val latest by rememberUpdatedState(actions)
    DisposableEffect(lifecycle, scope) {
        val observer = ReaderPositionObserver(scope) { latest }
        lifecycle.addObserver(observer)
        onDispose { observer.detach(lifecycle) }
    }
    // Replacing a LifecycleOwner is not a book exit.
    DisposableEffect(Unit) {
        onDispose {
            latest.flush("reader_dispose")
            latest.cancelAutoScrollResume()
        }
    }
}
