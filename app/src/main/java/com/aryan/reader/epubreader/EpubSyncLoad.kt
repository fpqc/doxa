package com.aryan.reader.epubreader

import com.aryan.reader.paginatedreader.TtsChunk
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
    nativeVertical: Boolean,
    isWebView: () -> Boolean,
    chunksForChapter: suspend (Int) -> List<TtsChunk>?,
    currentView: () -> InteractiveWebView?,
    startPage: suspend (request: Long, page: Int?, paused: Boolean, whole: Boolean) -> Unit,
    startPassage: (SpeechPosition.Passage, List<TtsChunk>?, Int?) -> Unit,
) {
    val request = ReaderSpeechRequests.next()
    trackStart(request)
    scope.launch {
        when (val target = action.position) {
            is SpeechPosition.Page -> startPage(request, target.bookPage, !action.play, false)
            is SpeechPosition.Passage -> {
                val chunks = if (isWebView()) chunksForChapter(target.chapter) else null
                if (ReaderSpeechRequests.valid(request)) startPassage(target, chunks, null)
                // Selection may start its own permission request. Only retire our own transition.
                abandonStart(request)
            }
            is SpeechPosition.Vertical -> if (nativeVertical) {
                startPage(request, null, !action.play, true)
            } else {
                val chunks = chunksForChapter(target.chapter).orEmpty()
                requestWebSpeechChunk(target.chapter, request, chunks, currentView) { index ->
                    if (index != null) {
                        val chunk = chunks[index]
                        val passage = SpeechPosition.Passage(
                            target.chapter, chunk.sourceCfi, chunk.startOffsetInSource, wholeChunk = true
                        )
                        startPassage(passage, chunks, index)
                    }
                    abandonStart(request)
                }
            }
        }
    }
}
