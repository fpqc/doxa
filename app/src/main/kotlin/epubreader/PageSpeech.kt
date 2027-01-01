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

import io.github.fpqc.doxa.paginatedreader.LocatorConverter
import androidx.compose.runtime.State
import io.github.fpqc.doxa.ReaderAutoScrollSession
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import kotlinx.coroutines.CoroutineScope
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.MainViewModel
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.paginatedreader.BookPaginator

internal class PageSpeech(
    val tracking: EpubSpeechTracking, val surface: EpubSpeechSurface, val starts: EpubSpeechStarts,
    val speechState: State<TtsState>, val liveSpeech: State<TtsState>,
    val speechBook: ReaderSpeechBook?, val narration: EpubNarration?,
    val applySync: (SyncEvent) -> Unit,
) {
    val syncSpeechOnTurn by surface.speechFollow.syncState
    val ttsState by speechState

    @Composable
    fun highlight(): Boolean {
        val context = LocalContext.current
        var highlightWords by remember(context) { mutableStateOf(loadWordHighlight(context)) }
        androidx.lifecycle.compose.LifecycleResumeEffect(context) {
            highlightWords = loadWordHighlight(context)
            onPauseOrDispose { }
        }
        return highlightWords && surface.ownsPlayback && narration?.active != true &&
            !ttsState.sessionFinished && !ttsState.sessionEndedByStop
    }
}


@androidx.annotation.OptIn(UnstableApi::class)
@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun bindPageSpeech(
    page: BookPage, scope: CoroutineScope, viewModel: MainViewModel, navigation: EpubReaderNavigationState,
    search: EpubSearchSession, scrollSession: ReaderAutoScrollSession, coverImagePath: String?,
    replacements: EpubReplacementRules, prefs: EpubReaderReadingPrefsState, selectedUri: Uri?,
    locatorConverter: LocatorConverter, liveSpeech: State<TtsState>,
): PageSpeech = with(page) {
    val context = LocalContext.current
    val bookPosition = reading.position
    val paginatorState = reading.layout.paginatorState
    val paginator by paginatorState
    val currentChapterIndexState = viewport.state.currentChapterIndexState
    val savedViewport = rememberSaveable(bookId) { mutableStateOf(SpeechViewport.Attached) }
    val speechFollow = remember(context, bookId) { EpubSpeechFollow(loadReadAloudSync(context), savedViewport) }
    val ttsController = viewModel.ttsController
    val speechBook = rememberSpeechBook(paginator as? BookPaginator)
    val speechProjection = rememberUpdatedState(speechBook)
    val speechSession = remember(bookId, paginatorState, liveSpeech) {
        EpubSpeechSession(bookId, paginatorState, speechProjection, liveSpeech)
    }
    val speechState = remember(liveSpeech) { readerSpeechState(liveSpeech) }
    val ttsState by speechState
    LaunchedEffect(ttsState.errorMessage) { ttsState.errorMessage?.let { viewModel.showBanner(it, isError = true) } }
    val speechSurface = EpubSpeechSurface(
        viewport, navigation, search, speechSession, speechFollow, speechState, epubBook.title,
        LocalLifecycleOwner.current.lifecycle, context,
    )

    val speechTracking = remember(speechSession, speechFollow, epubBook, locatorConverter, bookPosition) {
        EpubSpeechTracking(speechSession, speechFollow, epubBook, locatorConverter, bookPosition)
    }

    speechSurface.TrackDetachment()
    BindSpeechProjection(bookId, paginator as? BookPaginator, speechBook, replacements.speech)

    val requestSpeechPermission = rememberSpeechPermissionRequest(speechSession.permission) {
        speechSurface.ownsPlayback && !ttsState.sessionEndedByStop && !ttsState.sessionFinished
    }
    val speechStarts = EpubSpeechStarts(
        speechSurface, scope, scrollSession, requestSpeechPermission, locatorConverter,
        epubBook, coverImagePath, replacements, prefs, ttsController,
    )
    val applySync = rememberEpubSyncCommands(speechSurface, speechStarts, epubBook.title, ttsController, speechState)

    speechSurface.Observe(ttsController, applySync)

    val narration = rememberEpubNarration(
        bookId, epubBook, selectedUri, paginatorState, currentChapterIndexState,
    )
    viewport.FollowNarration(narration, bookId, epubBook, locatorConverter)

    speechTracking.FollowVertical(ttsState, viewport)
    PageSpeech(speechTracking, speechSurface, speechStarts, speechState, liveSpeech, speechBook, narration, applySync)
}

@Composable
private fun EpubViewport.FollowNarration(
    narration: EpubNarration?, bookId: String, epubBook: EpubBook, locatorConverter: LocatorConverter,
) {
    narration?.Follow(
        state.currentChapterIndexState, state.lastKnownLocatorState, bookId, epubBook, locatorConverter,
        currentRenderMode, paginator, paginatedPagerState, spreads(), isTwoPageSpread,
    ) { target, keepVisible ->
        requestNativeVerticalLocatorScroll(target, keepVisible = keepVisible)
    }
}
