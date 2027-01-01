/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
package io.github.fpqc.doxa.epubreader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.paginatedreader.LocatorConverter
import io.github.fpqc.doxa.paginatedreader.NativeVerticalLocation
import io.github.fpqc.doxa.shared.ReaderMotionPolicy
import io.github.fpqc.doxa.shared.ui.SharedEpubSliderRowHeight
import io.github.fpqc.doxa.shared.ui.SharedMobileNowListeningBarHost
import io.github.fpqc.doxa.shared.ui.animatedPadding
import io.github.fpqc.doxa.shared.ui.rememberAnimatedDpState
import io.github.fpqc.doxa.shared.ui.sharedEpubOverlayPadding
import io.github.fpqc.doxa.shared.ui.sharedMobileEpubMediaOverlayBottomPadding
import io.github.fpqc.doxa.tts.TtsController
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import io.github.fpqc.doxa.tts.loadReaderTtsOverlaySize
import io.github.fpqc.doxa.tts.readerTtsOverlayAlignmentBias
import io.github.fpqc.doxa.tts.saveReaderTtsOverlaySize
import kotlinx.coroutines.delay

/** A synced resume is owned by the Sync controller. A pause always reaches
 * the transport after recording the hold, even if it was already buffering. */
internal fun TtsController.toggleReaderSpeech(playing: Boolean, sync: Boolean, applySync: (SyncEvent) -> Unit) {
    if (playing) {
        if (sync) applySync(SyncEvent.Pause)
        pause()
    } else if (sync) {
        applySync(SyncEvent.Play)
    } else {
        resume()
    }
}

/** Keep both padding animations alive across visibility changes. Back to
 * Read Aloud paints above the speech controls and below authored narration. */
@Composable
internal fun BoxScope.EpubSpeechControls(
    ttsController: TtsController,
    speechState: State<TtsState>,
    speechFollow: EpubSpeechFollow,
    isTtsSessionActive: Boolean,
    prefs: EpubReaderReadingPrefsState,
    motionPolicy: ReaderMotionPolicy,
    viewport: EpubViewport,
    bottomChromePadding: Dp,
    floatingPageInfo: Boolean,
    pageInfoBarHeight: Dp,
    epubSliderChromeVisible: Boolean,
    markerInset: Dp,
    narration: EpubNarration?,
    book: EpubBook,
    bookId: String,
    pendingSource: Int?,
    returnBlocked: Boolean,
    verticalLocation: State<NativeVerticalLocation?>,
    locatorConverter: LocatorConverter,
    onSyncChange: (Boolean) -> Unit,
    applySync: (SyncEvent) -> Unit,
    openSettings: () -> Unit,
) {
    val showBars = viewport.showBars
    val context = LocalContext.current
    val ttsState by speechState
    val syncSpeechOnTurn by speechFollow.syncState
    var ttsOverlaySize by remember(context) { mutableStateOf(loadReaderTtsOverlaySize(context)) }
    val pageInfoReserve = if (showBars && floatingPageInfo && prefs.pageInfoPosition == PageInfoPosition.BOTTOM) {
        pageInfoBarHeight
    } else 0.dp
    val ttsOverlayPadding = rememberAnimatedDpState(
        targetValue = sharedEpubOverlayPadding(
            bottomChromePadding, showBars,
            sliderReserve = if (showBars && epubSliderChromeVisible) SharedEpubSliderRowHeight + markerInset else 0.dp,
            pageInfoReserve = pageInfoReserve,
        ),
        durationMillis = motionPolicy.durationMillis(200),
    )
    val mediaOverlayBottomPadding = rememberAnimatedDpState(
        targetValue = sharedMobileEpubMediaOverlayBottomPadding(bottomChromePadding, pageInfoReserve, chromeVisible = showBars),
        durationMillis = motionPolicy.durationMillis(200),
    )

    val ttsAlignmentBias by animateFloatAsState(
        targetValue = readerTtsOverlayAlignmentBias(ttsOverlaySize),
        animationSpec = tween(motionPolicy.durationMillis(200)),
        label = "TtsAlignAnimation"
    )

    AnimatedVisibility(
        visible = isTtsSessionActive && showBars,
        enter = if (motionPolicy.reduceMotion) {
            androidx.compose.animation.EnterTransition.None
        } else {
            slideInVertically(animationSpec = tween(200)) { it } + fadeIn(animationSpec = tween(200))
        },
        exit = if (motionPolicy.reduceMotion) {
            androidx.compose.animation.ExitTransition.None
        } else {
            slideOutVertically(animationSpec = tween(200)) { it } + fadeOut(animationSpec = tween(200))
        },
        modifier = Modifier
            .align(BiasAlignment(ttsAlignmentBias, 1f))
            .animatedPadding(bottom = ttsOverlayPadding)
            .padding(horizontal = 16.dp)
    ) {
        TtsOverlayControls(
            ttsController = ttsController,
            ttsState = ttsState,
            currentTtsMode = prefs.currentTtsMode,
            overlaySize = ttsOverlaySize,
            onOverlaySizeChange = { newSize ->
                ttsOverlaySize = newSize
                saveReaderTtsOverlaySize(context, newSize)
            },
            syncEnabled = syncSpeechOnTurn,
            onSyncChange = onSyncChange,
            onTogglePlayback = { ttsController.toggleReaderSpeech(ttsState.isPlaying, syncSpeechOnTurn, applySync) },
            onOpenTtsSettings = openSettings,
            onClose = { ttsController.stop() },
            readerMotionPolicy = motionPolicy
        )
    }

    val chapter = ttsState.returnChapter(bookId, book.title, pendingSource, syncSpeechOnTurn, returnBlocked)
    val cfi = ttsState.sourceCfi
    if (isTtsSessionActive && chapter != null && cfi != null) {
        EpubSpeechReturn(
            showBars, chapter, cfi, ttsState.startOffsetInSource, ttsState.currentText.orEmpty(),
            viewport.currentRenderMode == RenderMode.PAGINATED, viewport.isTwoPageSpread,
            viewport.paginatedPagerState, viewport.paginator, verticalLocation,
            { locatorConverter.getLocatorFromCfi(book, chapter, cfi) },
        ) {
            speechFollow.returnToSpeech()
            viewport.showBars = false
        }
    }

    EpubNarrationBar(
        narration, book.mediaOverlays.narrator,
        showBars, motionPolicy.reduceMotion,
        Modifier.align(BiasAlignment(1f, 1f))
            .animatedPadding(bottom = mediaOverlayBottomPadding)
            .padding(horizontal = 16.dp)
    )
}

internal suspend fun EpubReaderListenUi.revealOnEntry() {
    revealBar = true
    delay(4_000L)
    revealBar = false
}

/** Keep Listen above auto-scroll and below the bottom toolbar. Word and
 * progress updates must not restart the brief reveal on entering a book. */
@Composable
internal fun BoxScope.EpubListenControls(
    listenUi: EpubReaderListenUi, showBars: Boolean, bottomChromePadding: Dp, bottomPadding: Dp,
) {
    val listenSession = listenUi.session
    LaunchedEffect(listenUi, listenSession != null) {
        if (listenSession != null) listenUi.revealOnEntry()
    }
    // The listen transport, stacked above the toolbar. Its stop button is the way
    // out of the read-aloud block without leaving the book.
    SharedMobileNowListeningBarHost(
        visible = showBars || listenUi.revealBar,
        state = listenSession,
        onTogglePlayback = { listenUi.togglePlayback() },
        onSkipBack = { listenUi.skipBack() },
        onSkipForward = { listenUi.skipForward() },
        onSkipChunkBack = { listenUi.skipChunkBack() },
        onSkipChunkForward = { listenUi.skipChunkForward() },
        onStop = { listenUi.stop() },
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(
                start = 12.dp,
                end = 12.dp,
                bottom = (if (showBars) bottomChromePadding else bottomPadding) + 12.dp,
            ),
    )
}

internal fun TtsState.returnChapter(
    id: String,
    title: String,
    pendingSource: Int?,
    sync: Boolean,
    blocked: Boolean,
): Int? {
    if (sync || blocked || sessionEndedByStop || sessionFinished || !isReaderSpeechFor(id, title)) return null
    return chapterIndex ?: pendingSource
}
