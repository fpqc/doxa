package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import io.github.fpqc.doxa.RenderMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/** Taps, keys and either pager's drags share a hold until the pager settles.
 * Only the most recent turn can commit. Losing the spread never selects a new page. */
internal class ManualPageTurns(
    private val scope: CoroutineScope,
    private val pages: RsvpPages?,
    private val sync: ReadAloudSyncController,
    private val send: (SyncEvent) -> Unit,
    private val browse: () -> Unit,
    private val canSync: () -> Boolean,
    private val page: () -> Int,
    private val awaitIdle: suspend () -> Unit,
) {
    private var active: Long? = null
    private var settling: Job? = null
    private var from = 0
    private var disposed = false

    fun begin(): Long? {
        if (disposed) return null
        browse()
        if (pages == null && !canSync()) return null
        settling?.cancel()
        settling = null
        from = page()
        active = if (pages != null) pages.beginTurn() else {
            send(SyncEvent.BeginTurn(SpeechPosition.Page(from)))
            sync.state.request.takeIf { sync.state.phase is SyncPhase.Turning }
        }
        return active
    }

    fun finish(id: Long?) {
        if (id == null || id != active || settling != null) return
        settling = scope.launch {
            awaitIdle()
            if (id != active) return@launch
            if (pages != null) {
                // The word lookup can outlive pager idle. Keep this turn's token so a
                // spread change cancels it even when the paginator itself survives.
                pages.settleTurn(id, from, page())
            } else {
                active = null
                if (canSync()) send(SyncEvent.Settle(id, SpeechPosition.Page(page())))
            }
        }
    }

    fun dispose(current: ManualPageTurns = this) {
        disposed = true
        settling?.cancel()
        val id = active ?: return
        active = null
        if (pages != null) pages.cancelTurn(id)
        // Returning to the original position is only valid across replacement in
        // the same reader. Leaving the book belongs to the speech binding.
        else if (current !== this && current.sync === sync) {
            val phase = sync.state.phase as? SyncPhase.Turning ?: return
            if (id == sync.state.request && canSync()) send(SyncEvent.Settle(id, phase.origin))
        }
    }
}

@Composable
internal fun rememberManualPageTurns(
    viewport: EpubViewport, jump: PaginatedJump, pages: RsvpPages?,
    sync: ReadAloudSyncController, send: (SyncEvent) -> Unit,
    browse: () -> Unit, canSync: () -> Boolean,
): ManualPageTurns {
    val scope = rememberCoroutineScope()
    val pager = viewport.paginatedPagerState
    val mode = viewport.currentRenderMode
    val latest by rememberUpdatedState(viewport)
    val currentBrowse by rememberUpdatedState(browse)
    val allowed by rememberUpdatedState(canSync)
    val turns = remember(jump, mode, pages, sync) {
        ManualPageTurns(
            scope, pages, sync, send, { currentBrowse() }, { allowed() },
            { latest.spreadToBookPage(pager.settledPage) },
        ) {
            withFrameNanos { }
            snapshotFlow { pager.isScrollInProgress }.first { !it }
        }
    }
    val current by rememberUpdatedState(turns)
    DisposableEffect(turns) { onDispose { turns.dispose(current) } }
    LaunchedEffect(turns) {
        if (mode != RenderMode.PAGINATED) return@LaunchedEffect
        val holds = mutableMapOf<DragInteraction.Start, Long>()
        merge(pager.interactionSource.interactions, jump.contentDrags.interactions).collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> turns.begin()?.let { holds[interaction] = it }
                is DragInteraction.Stop -> turns.finish(holds.remove(interaction.start))
                is DragInteraction.Cancel -> turns.finish(holds.remove(interaction.start))
            }
        }
    }
    return turns
}
