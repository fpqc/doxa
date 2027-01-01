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
    private val ownsSession get() = ReaderSpeechRequests.visible === this

    override val suppressPlayback: Boolean
        get() = ownsSession && active() && (controlsVisible() || controller.suppressPlayback)

    fun attach() {
        if (!active() || ownsSession) return
        ReaderSpeechRequests.visible = this
        if (ReaderSpeechRequests.interruptedBook == bookId) interruption(true)
        val state = playback()
        val sameSession = state.playbackSource == "READER" && state.bookId == bookId &&
            !state.sessionEndedByStop && !state.sessionFinished
        controller.restoreHold(ReaderSpeechRequests.current(), sameSession && !state.isPlaying)
        if (sameSession) reconcileControls(state, adopt = true)
    }

    /** Only an exact book ID can restore a pending hold. A legacy title-only reader
     * can still adopt controls, just as it can still follow its speech position. */
    fun reconcile(state: TtsState, title: String) {
        if (!ownsSession || !active()) return
        reconcileControls(state, state.isReaderSpeechFor(bookId, title) && !state.sessionEndedByStop && !state.sessionFinished)
    }

    private fun reconcileControls(state: TtsState, adopt: Boolean) {
        if (adopt) send(SyncEvent.Adopt(state.isPlaying || state.isLoading))
        send(if (controlsVisible()) SyncEvent.Open(position()) else SyncEvent.Close(position()))
    }

    fun detach() {
        // A second lifecycle event or a replaced screen cannot invalidate the new reader's work.
        if (!ownsSession) return
        ReaderSpeechRequests.visible = null
        val previous = ReaderSpeechRequests.current()
        val detachedRequest = ReaderSpeechRequests.next()
        permission.onDetach(previous, detachedRequest)
        controller.detach(detachedRequest)
    }

    override fun externalPlay(): Boolean {
        if (!ownsSession || !active()) return false
        if (controlsVisible()) send(SyncEvent.Open(position()))
        val held = controller.state.phase is SyncPhase.Held
        send(SyncEvent.ExternalPlay)
        return held
    }

    override fun pause() { if (ownsSession) send(SyncEvent.Pause) }
    override fun stop() { if (ownsSession) send(SyncEvent.Stop) }
    override fun interruption(active: Boolean) {
        if (ownsSession) send(if (active) SyncEvent.Interrupted else SyncEvent.FocusReturned)
    }

    override fun ready(request: Long) {
        // The service generation and the controller transition number are independent.
        if (ownsSession && ReaderSpeechRequests.valid(request)) send(SyncEvent.Ready(controller.state.request))
    }
}
