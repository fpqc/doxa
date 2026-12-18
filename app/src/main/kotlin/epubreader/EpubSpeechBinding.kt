package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.tts.ReaderSpeechRequests
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState

/** One main-thread connection between a book's Sync controller and the longer-lived service. */
internal class EpubSpeechBinding(
    override val bookId: String,
    private val controller: ReadAloudSyncController,
    private val permission: PendingSpeechPermission,
    private val active: () -> Boolean,
    private val controlsVisible: () -> Boolean,
    private val position: () -> SpeechPosition,
    private val playback: () -> TtsState,
    private val send: (SyncEvent) -> Unit,
) : ReaderSpeechRequests.VisibleReader {
    override val suppressPlayback: Boolean
        get() = active() && (controlsVisible() || controller.suppressPlayback)

    fun attach() {
        if (!active()) return
        ReaderSpeechRequests.visible = this
        if (ReaderSpeechRequests.interruptedBook == bookId) interruption(true)
        val state = playback()
        val sameSession = state.playbackSource == "READER" && state.bookId == bookId &&
            !state.sessionEndedByStop && !state.sessionFinished
        controller.restoreHold(ReaderSpeechRequests.current(), sameSession && !state.isPlaying)
        if (sameSession) {
            send(SyncEvent.Adopt(state.isPlaying || state.isLoading))
            send(if (controlsVisible()) SyncEvent.Open(position()) else SyncEvent.Close(position()))
        }
    }

    fun detach() {
        // A second lifecycle event or a replaced screen cannot invalidate the new reader's work.
        if (ReaderSpeechRequests.visible !== this) return
        ReaderSpeechRequests.visible = null
        val previous = ReaderSpeechRequests.current()
        val detachedRequest = ReaderSpeechRequests.next()
        permission.onDetach(previous, detachedRequest)
        controller.detach(detachedRequest)
    }

    override fun externalPlay(): Boolean {
        if (!active()) return false
        if (controlsVisible()) send(SyncEvent.Open(position()))
        val held = controller.state.phase is SyncPhase.Held
        send(SyncEvent.ExternalPlay)
        return held
    }

    override fun pause() = send(SyncEvent.Pause)
    override fun stop() = send(SyncEvent.Stop)
    override fun interruption(active: Boolean) =
        send(if (active) SyncEvent.Interrupted else SyncEvent.FocusReturned)

    override fun ready(request: Long) {
        // The service generation and the controller transition number are independent.
        if (ReaderSpeechRequests.valid(request)) send(SyncEvent.Ready(controller.state.request))
    }
}
