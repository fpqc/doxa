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
package io.github.fpqc.doxa

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.shared.TTS_PLAYBACK_SOURCE_AUDIOBOOK
import io.github.fpqc.doxa.shared.sharedReaderTtsMiniBarBottomPaddingDp
import io.github.fpqc.doxa.shared.shouldShowSharedReaderTtsMiniBar
import io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination
import io.github.fpqc.doxa.shared.ui.SharedReaderTtsMiniBar
import io.github.fpqc.doxa.tts.toSharedReaderTtsMiniBarState

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.AppPlaybackOverlay(
    viewModel: MainViewModel,
    uiState: ReaderScreenState,
    currentDestination: SharedMobileAppDestination?,
) {
    val ttsController = viewModel.ttsController
    val ttsState by ttsController.ttsState.collectAsStateWithLifecycle()
    val isOnReaderRoute = currentDestination?.isReader == true
    val ttsMiniBarState = remember(ttsState) { ttsState.toSharedReaderTtsMiniBarState() }
    val showTtsMiniBar = shouldShowSharedReaderTtsMiniBar(
        state = ttsMiniBarState,
        isOnReaderRoute = isOnReaderRoute
    )
    val miniBarBottomPadding = sharedReaderTtsMiniBarBottomPaddingDp(
        isOnMainRoute = currentDestination == SharedMobileAppDestination.MAIN
    ).dp
    // TTS-audiobook notification taps are application-scoped.  Keeping
    // this sheet outside the routes means the playback surface opens over
    // the home, reader, and settings routes alike, without disturbing the
    // running TTS session.
    uiState.pendingAudiobookTtsPlayerTarget?.let { target ->
        val liveChapterTitle = ttsState.chapterTitle?.takeIf {
            ttsState.playbackSource == TTS_PLAYBACK_SOURCE_AUDIOBOOK &&
                ttsState.bookId == target.bookId
        }
        val playerItem = remember(target, liveChapterTitle) {
            target.toTtsAudiobookUiItem().let { item ->
                liveChapterTitle?.let { item.copy(chapter = it) } ?: item
            }
        }
        BookTtsPlayerSheet(
            item = playerItem,
            onDismiss = { viewModel.dismissAudiobookTtsPlayerTarget(target.bookId) },
        )
    }

    AnimatedVisibility(
        visible = showTtsMiniBar,
        enter = slideInVertically(animationSpec = tween(200)) { it } + fadeIn(animationSpec = tween(200)),
        exit = slideOutVertically(animationSpec = tween(200)) { it } + fadeOut(animationSpec = tween(200)),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = miniBarBottomPadding)
    ) {
        SharedReaderTtsMiniBar(
            state = ttsMiniBarState,
            onTogglePlayPause = {
                if (ttsState.isPlaying) ttsController.pause() else ttsController.resume()
            },
            onPreviousChunk = { ttsController.skipToPreviousChunk() },
            onNextChunk = { ttsController.skipToNextChunk() },
            onOpenReader = {
                ttsState.bookId?.let { bookId ->
                    viewModel.openTtsNotificationTarget(
                        bookId = bookId,
                        sourceCfi = ttsState.sourceCfi,
                        startOffset = ttsState.startOffsetInSource.takeIf { it >= 0 },
                        chapterIndex = ttsState.chapterIndex,
                        pageIndex = ttsState.pageIndex
                    )
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}
