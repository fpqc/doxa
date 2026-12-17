package com.aryan.reader.epubreader

import com.aryan.reader.tts.ReaderSpeechRequests
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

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
