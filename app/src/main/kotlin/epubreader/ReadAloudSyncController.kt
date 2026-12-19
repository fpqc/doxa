package io.github.fpqc.doxa.epubreader

internal sealed interface SpeechPosition {
    data class Passage(val chapter: Int, val cfi: String, val offset: Int, val wholeChunk: Boolean) : SpeechPosition
    data class Page(val bookPage: Int) : SpeechPosition
    data class Vertical(val chapter: Int, val item: Int, val offset: Int) : SpeechPosition
}

internal sealed interface SyncPhase {
    data object Inactive : SyncPhase
    data object Playing : SyncPhase
    data object Paused : SyncPhase
    data class Waiting(val page: SpeechPosition.Page) : SyncPhase
    data class Starting(val target: SpeechPosition, val playWhenReady: Boolean) : SyncPhase
    data class Turning(val origin: SpeechPosition, val pending: Starting?) : SyncPhase
    data class Held(val origin: SpeechPosition, val resumeOnClose: Boolean, val pending: Starting?) : SyncPhase
}

internal sealed interface SyncEvent {
    data class Enable(val active: Boolean, val playing: Boolean) : SyncEvent
    data class Adopt(val playing: Boolean) : SyncEvent
    data class Open(val origin: SpeechPosition) : SyncEvent
    data class Close(val position: SpeechPosition, val selected: Boolean = false) : SyncEvent
    data class BeginTurn(val origin: SpeechPosition) : SyncEvent
    data class Settle(val request: Long, val position: SpeechPosition) : SyncEvent
    data class Start(val position: SpeechPosition, val play: Boolean = true) : SyncEvent
    data class Ready(val request: Long) : SyncEvent
    data object Play : SyncEvent
    data object ExternalPlay : SyncEvent
    data object Pause : SyncEvent
    data object Stop : SyncEvent
    data object Interrupted : SyncEvent
    data object FocusReturned : SyncEvent
    data object Disable : SyncEvent
    data object Detach : SyncEvent
}

internal sealed interface SyncAction {
    data object Silence : SyncAction
    data object Resume : SyncAction
    data object CloseControls : SyncAction
    data class Load(val position: SpeechPosition, val request: Long, val play: Boolean) : SyncAction
}

internal data class ReadAloudSyncState(
    val phase: SyncPhase = SyncPhase.Inactive,
    val request: Long = 0,
    val interrupted: Boolean = false,
    val deferred: SyncAction? = null,
)

internal class ReadAloudSyncController {
    private val observed = androidx.compose.runtime.mutableStateOf(ReadAloudSyncState())
    var state: ReadAloudSyncState
        get() = observed.value
        private set(value) { observed.value = value }

    private var detachedHold: Pair<Long, SpeechPosition>? = null

    fun detach(generation: Long) {
        val held = state.phase as? SyncPhase.Held
        dispatch(SyncEvent.Detach)
        if (held?.resumeOnClose == true) detachedHold = generation to held.origin
    }

    fun restoreHold(generation: Long, samePausedSession: Boolean) {
        val hold = detachedHold
        detachedHold = null
        if (samePausedSession && hold?.first == generation && state.phase == SyncPhase.Inactive) {
            state = state.copy(phase = SyncPhase.Held(hold.second, true, null))
        }
    }

    private var loadingRequest: Long? = null
    private var loadingTransition = 0L

    fun trackStart(request: Long) {
        loadingRequest = request
        loadingTransition = state.request
    }

    inline fun prepareStart(request: Long, prepare: () -> Boolean) {
        var submitted = false
        try {
            submitted = prepare()
        } finally {
            if (!submitted) abandonStart(request)
        }
    }

    fun waitForText(request: Long, page: Int) {
        val phase = state.phase as? SyncPhase.Starting ?: return
        if (request != loadingRequest || loadingTransition != state.request) return
        state = state.copy(
            phase = if (phase.playWhenReady) SyncPhase.Waiting(SpeechPosition.Page(page)) else SyncPhase.Paused,
            request = state.request + 1, deferred = null
        )
    }

    fun abandonStart(request: Long) {
        if (request == loadingRequest && state.request == loadingTransition && state.phase is SyncPhase.Starting) {
            dispatch(SyncEvent.Stop)
        }
    }

    val suppressPlayback: Boolean get() = state.interrupted || when (val phase = state.phase) {
        is SyncPhase.Held, is SyncPhase.Turning, is SyncPhase.Waiting, SyncPhase.Paused -> true
        is SyncPhase.Starting -> !phase.playWhenReady
        else -> false
    }

    fun dispatch(event: SyncEvent): List<SyncAction> {
        if (event == SyncEvent.Interrupted) {
            state = state.copy(interrupted = true)
            return emptyList()
        }
        if (event == SyncEvent.FocusReturned) {
            val deferred = state.deferred
            state = state.copy(interrupted = false, deferred = null)
            return listOfNotNull(deferred)
        }
        detachedHold = null
        val actions = transition(event)
        if (!state.interrupted) return actions
        val deferred = actions.firstOrNull { it is SyncAction.Load || it == SyncAction.Resume }
        if (deferred != null) state = state.copy(deferred = deferred)
        return actions.filter { it != deferred }
    }

    private fun transition(event: SyncEvent): List<SyncAction> {
        val phase = state.phase
        fun change(next: SyncPhase, vararg actions: SyncAction, invalidate: Boolean = true): List<SyncAction> {
            state = state.copy(phase = next, request = state.request + if (invalidate) 1 else 0, deferred = null)
            return actions.toList()
        }
        fun load(position: SpeechPosition, play: Boolean) =
            change(SyncPhase.Starting(position, play), SyncAction.Load(position, state.request + 1, play))
        fun resume(pending: SyncPhase.Starting?) = if (pending != null) load(pending.target, true)
            else change(SyncPhase.Playing, SyncAction.Resume)
        return when (event) {
            SyncEvent.FocusReturned, SyncEvent.Interrupted -> error("Focus event handled by dispatch")
            is SyncEvent.Enable -> when {
                !event.active -> change(SyncPhase.Inactive)
                event.playing -> change(SyncPhase.Playing, SyncAction.CloseControls)
                else -> change(SyncPhase.Paused)
            }
            is SyncEvent.Adopt -> if (phase == SyncPhase.Inactive)
                change(if (event.playing) SyncPhase.Playing else SyncPhase.Paused) else emptyList()
            is SyncEvent.Start -> change(SyncPhase.Starting(event.position, event.play))
            is SyncEvent.Ready -> if (phase is SyncPhase.Starting && event.request == state.request)
                change(if (phase.playWhenReady) SyncPhase.Playing else SyncPhase.Paused, invalidate = false) else emptyList()
            is SyncEvent.Open -> when (phase) {
                SyncPhase.Inactive, is SyncPhase.Held -> emptyList()
                else -> {
                    val pending = (phase as? SyncPhase.Starting) ?: (phase as? SyncPhase.Turning)?.pending
                        ?: (phase as? SyncPhase.Waiting)?.let { SyncPhase.Starting(it.page, true) }
                    val armed = phase != SyncPhase.Paused && pending?.playWhenReady != false
                    change(SyncPhase.Held((phase as? SyncPhase.Turning)?.origin ?: event.origin, armed, pending), SyncAction.Silence)
                }
            }
            is SyncEvent.Close -> when {
                phase !is SyncPhase.Held -> emptyList()
                event.position != phase.origin && (phase.resumeOnClose || event.selected) ->
                    load(event.position, phase.resumeOnClose)
                phase.resumeOnClose -> resume(phase.pending)
                else -> change(SyncPhase.Paused)
            }
            is SyncEvent.BeginTurn -> when (phase) {
                is SyncPhase.Waiting -> change(SyncPhase.Turning(event.origin, SyncPhase.Starting(phase.page, true)), SyncAction.Silence)
                SyncPhase.Playing -> change(SyncPhase.Turning(event.origin, null), SyncAction.Silence)
                is SyncPhase.Starting -> if (phase.playWhenReady)
                    change(SyncPhase.Turning(event.origin, phase), SyncAction.Silence) else emptyList()
                is SyncPhase.Turning -> change(phase)
                else -> emptyList()
            }
            is SyncEvent.Settle -> when {
                phase !is SyncPhase.Turning || event.request != state.request -> emptyList()
                event.position == phase.origin -> resume(phase.pending)
                else -> load(event.position, true)
            }
            SyncEvent.ExternalPlay -> if (phase is SyncPhase.Held)
                change(phase.copy(resumeOnClose = true), invalidate = false)
                else change(SyncPhase.Playing)
            SyncEvent.Play -> listOf(SyncAction.CloseControls) + resume((phase as? SyncPhase.Held)?.pending)
            SyncEvent.Pause -> change(if (phase is SyncPhase.Held) phase.copy(resumeOnClose = false, pending = null)
                else SyncPhase.Paused)
            SyncEvent.Stop, SyncEvent.Detach -> {
                state = ReadAloudSyncState(request = state.request + 1)
                emptyList()
            }
            SyncEvent.Disable -> {
                val release = phase is SyncPhase.Turning || phase is SyncPhase.Held && phase.resumeOnClose
                val pending = (phase as? SyncPhase.Turning)?.pending ?: (phase as? SyncPhase.Held)?.pending
                when {
                    !release -> change(SyncPhase.Inactive)
                    pending != null -> change(SyncPhase.Inactive, SyncAction.Load(pending.target, state.request + 1, true))
                    else -> change(SyncPhase.Inactive, SyncAction.Resume)
                }
            }
        }
    }
}
