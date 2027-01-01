package io.github.fpqc.doxa.epubreader

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.tts.ReaderSpeechRequests
import io.github.fpqc.doxa.tts.TtsController
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import kotlinx.coroutines.isActive

/** Sync can issue a last resume while turning off. Keep its loads alive until book exit. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun rememberEpubSyncCommands(
    bookId: String,
    title: String,
    controller: ReadAloudSyncController,
    permission: PendingSpeechPermission,
    sync: State<Boolean>,
    lifecycle: Lifecycle,
    tts: TtsController,
    speech: State<TtsState>,
    readerVisible: () -> Boolean,
    controlsVisible: () -> Boolean,
    position: () -> SpeechPosition,
    closeControls: () -> Unit,
    startPage: suspend (Long, Int?, Boolean, Boolean) -> Unit,
    startPassage: (SpeechPosition.Passage) -> Unit,
): (SyncEvent) -> Unit = key(bookId) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun apply(event: SyncEvent) {
        if (!scope.isActive) return
        for (action in controller.dispatch(event)) when (action) {
            SyncAction.Silence -> {
                ReaderSpeechRequests.invalidate()
                tts.syncTransport(bookId, play = false)
            }
            SyncAction.Resume -> tts.syncTransport(bookId, play = true)
            SyncAction.ShowPlayHint -> Toast.makeText(context, R.string.tts_sync_play_hint, Toast.LENGTH_SHORT).show()
            SyncAction.CloseControls -> closeControls()
            is SyncAction.Load -> controller.loadForReader(action, scope, startPage, startPassage)
        }
    }

    val latestApply by rememberSpeechCallback(::apply)
    val latestPosition by rememberSpeechCallback(position)
    val latestVisible by rememberSpeechCallback(readerVisible)
    val latestControls by rememberSpeechCallback(controlsVisible)
    val enabled by sync
    val binding = remember(lifecycle, enabled, controller, permission, tts) {
        EpubSpeechBinding(
            bookId, controller, permission,
            active = { enabled && latestVisible() },
            controlsVisible = { latestControls() },
            position = { latestPosition() },
            playback = { tts.ttsState.value },
            send = { latestApply(it) },
        )
    }
    DisposableEffect(binding) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> binding.attach()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> binding.detach()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        binding.attach()
        onDispose {
            lifecycle.removeObserver(observer)
            binding.detach()
            if (enabled) controller.dispatch(SyncEvent.Detach)
            permission.clear()
        }
    }

    // Read the owner-filtered state here. A dormant reader must not resume over Listen.
    val state by speech
    LaunchedEffect(binding, controlsVisible(), state.playbackSource, state.bookId, state.sessionEndedByStop) {
        binding.reconcile(state, title)
    }
    remember { { event: SyncEvent -> latestApply(event) } }
}
