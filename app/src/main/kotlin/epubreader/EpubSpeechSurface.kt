package io.github.fpqc.doxa.epubreader

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.tts.ReaderSpeechRequests
import io.github.fpqc.doxa.tts.TtsController
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState

/** Sync reads the live controls and settled position, including while a turn is in flight. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class EpubSpeechSurface(
    private val viewport: EpubViewport,
    private val navigation: EpubReaderNavigationState,
    private val search: EpubSearchSession,
    private val speechSession: EpubSpeechSession,
    private val speechFollow: EpubSpeechFollow,
    speech: State<TtsState>,
    val lifecycle: Lifecycle,
    private val context: Context,
) {
    private val ttsState by speech
    private val syncSpeechOnTurn by speechFollow.syncState
    private val nativeVerticalLocation by viewport.state.nativeVerticalLocationState

    fun readerVisible() = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
        (context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager).isInteractive

    fun controlsVisible() = viewport.showBars || search.state.isSearchActive || navigation.showFormatAdjustmentBars

    fun position(): SpeechPosition = when {
        viewport.currentRenderMode == RenderMode.PAGINATED -> SpeechPosition.Page(viewport.spreadToBookPage(viewport.paginatedPagerState.settledPage))
        else -> SpeechPosition.Vertical(viewport.currentChapterIndex, nativeVerticalLocation?.firstVisibleItemIndex ?: 0,
            nativeVerticalLocation?.firstVisibleItemScrollOffset ?: 0)
    }

    fun enterSyncedReading() {
        if (syncSpeechOnTurn) {
            viewport.showBars = false
            navigation.showFormatAdjustmentBars = false
            search.close()
        }
    }

    @Composable
    fun Observe(ttsController: TtsController, title: String, applySync: (SyncEvent) -> Unit) {
        val syncController = speechSession.sync
        val bookId = speechSession.bookId
        val paginatedPagerState = viewport.paginatedPagerState
        val isTwoPageSpread = viewport.isTwoPageSpread
        val paginator by viewport.layout.paginatorState
        fun automaticSpeechActive() = syncSpeechOnTurn && readerVisible() && !controlsVisible() &&
            viewport.currentRenderMode == RenderMode.PAGINATED && !syncController.suppressPlayback

        TtsSessionObserver(
            syncActive = ::automaticSpeechActive,
            ttsController = ttsController,
            bookId = bookId,
            paginator = paginator,
            pagerState = paginatedPagerState,
            onEnded = {
                speechSession.ended()
                applySync(SyncEvent.Stop)
            },
            isTwoPageSpread = isTwoPageSpread,
        )

        TtsHighlightHandler(
            follow = speechFollow.followsPages(viewport.showBars) && ttsState.isReaderSpeechFor(bookId, title),
            beforeFollow = follow@{ target ->
                val from = paginatedPagerState.currentPage
                val book = paginator as? BookPaginator ?: return@follow true
                if (target <= from + 1 || !ttsState.advancingSpeech() || !automaticSpeechActive()) return@follow true
                val request = ReaderSpeechRequests.current()
                var paused = false
                val active = { ReaderSpeechRequests.valid(request) && automaticSpeechActive() }
                val finished = dwellOnIllustrations(from + 1 until target, active, {
                    book.firstSpeechOnSpread(it, isTwoPageSpread) == null
                }) {
                    if (!paused) ttsController.syncTransport(bookId, play = false)
                    paused = true
                    paginatedPagerState.scrollToPage(it)
                }
                if (finished && paused) ttsController.syncTransport(bookId, play = true)
                finished
            },
            manualSpeechTurnActive = { syncController.state.phase is SyncPhase.Turning ||
                syncController.state.phase is SyncPhase.Waiting || (syncSpeechOnTurn && viewport.showBars) },
            ttsState = ttsState,
            currentRenderMode = viewport.currentRenderMode,
            paginator = paginator,
            pagerState = paginatedPagerState,
            ttsChapterIndex = ttsState.chapterIndex ?: speechSession.pendingSource,
            isTwoPageSpread = isTwoPageSpread,
        )
    }
}
