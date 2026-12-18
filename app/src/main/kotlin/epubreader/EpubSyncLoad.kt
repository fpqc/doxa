package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import io.github.fpqc.doxa.tts.ReaderSpeechRequests
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// Local function references can compare equal across recompositions even when
// the captured speech book changed from null to ready, or the spread changed.
internal fun <T : Function<*>> speechCallbackState(callback: T) =
    mutableStateOf(callback, referentialEqualityPolicy())

@Composable
internal inline fun <T : Function<*>> rememberSpeechCallback(callback: T): State<T> =
    remember { speechCallbackState(callback) }.apply { value = callback }

/**
 * Register the service request before launching work. The action's own number identifies
 * a Sync transition and cannot invalidate an older service request from another reader.
 */
internal fun ReadAloudSyncController.loadForReader(
    action: SyncAction.Load,
    scope: CoroutineScope,
    startPage: suspend (request: Long, page: Int?, paused: Boolean, whole: Boolean) -> Unit,
    startPassage: (SpeechPosition.Passage) -> Unit,
) {
    val request = ReaderSpeechRequests.next()
    trackStart(request)
    scope.launch {
        when (val target = action.position) {
            is SpeechPosition.Page -> startPage(request, target.bookPage, !action.play, false)
            is SpeechPosition.Passage -> {
                if (ReaderSpeechRequests.valid(request)) startPassage(target)
                // Selection may start its own permission request. Only retire our own transition.
                abandonStart(request)
            }
            is SpeechPosition.Vertical -> startPage(request, null, !action.play, true)
        }
    }
}
