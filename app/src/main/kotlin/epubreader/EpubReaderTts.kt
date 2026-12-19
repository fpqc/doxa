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

import io.github.fpqc.doxa.paginatedreader.speechMatchesChapter
import io.github.fpqc.doxa.tts.ReaderSpeechRequests

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.core.content.edit
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.EpubPageSpread
import io.github.fpqc.doxa.paginatedreader.IPaginator
import io.github.fpqc.doxa.tts.TtsController
import io.github.fpqc.doxa.tts.TtsPlaybackManager
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsMode
import kotlinx.coroutines.launch

private const val TTS_MODE_KEY = "tts_mode"

@Suppress("unused")
@OptIn(UnstableApi::class)
fun saveTtsMode(context: Context, mode: TtsMode) {
    val prefs = context.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
    prefs.edit { putString(TTS_MODE_KEY, mode.name) }
}

// A new document can publish its cursor before Android starts that utterance.
// The follow effect is keyed by the cursor, so it will not run again on ready.
@OptIn(UnstableApi::class)
internal fun TtsPlaybackManager.TtsState.advancingSpeech() =
    !sessionFinished && !sessionEndedByStop && (isPlaying || (bookStream && isLoading))

@OptIn(UnstableApi::class)
internal fun TtsPlaybackManager.TtsState.isReaderStream(id: String?): Boolean =
    bookStream && playbackSource == "READER" && bookId == id

@OptIn(UnstableApi::class)
@Composable
fun TtsSessionObserver(
    syncActive: () -> Boolean,
    ttsController: TtsController,
    bookId: String?,
    paginator: IPaginator?,
    pagerState: PagerState,
    onEnded: () -> Unit,
    isTwoPageSpread: Boolean,
) {
    val syncing = rememberUpdatedState(syncActive)
    val currentPaginator = rememberUpdatedState(paginator)
    val currentPager = rememberUpdatedState(pagerState)
    val ended = rememberUpdatedState(onEnded)
    val spread = rememberUpdatedState(isTwoPageSpread)

    LaunchedEffect(ttsController, bookId) {
        val states = ttsController.ttsState
        var handled = states.value.completionCount
        var playingHere = false
        states.collect { state ->
            // Stop clears the service's book and source fields.
            if (playingHere && state.sessionEndedByStop) ended.value()
            val ours = state.isReaderStream(bookId)
            playingHere = ours && state.isPlaying
            val completed = state.completionCount > handled
            handled = state.completionCount
            if (!ours || !completed) return@collect
            val request = state.completionRequest?.takeIf(ReaderSpeechRequests::valid) ?: return@collect
            ended.value()
            val book = currentPaginator.value as? BookPaginator ?: return@collect
            val pager = currentPager.value
            val paired = spread.value
            if (syncing.value()) launch {
                val active = {
                    ReaderSpeechRequests.valid(request) && syncing.value() &&
                        currentPaginator.value === book && currentPager.value === pager &&
                        paired == spread.value && states.value.isReaderStream(bookId) && states.value.sessionFinished
                }
                dwellOnIllustrations(pager.currentPage + 1 until pager.pageCount, active, {
                    book.firstSpeechOnSpread(it, paired) == null
                }, { pager.scrollToPage(it) })
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun TtsHighlightHandler(
    follow: Boolean,
    beforeFollow: suspend (Int) -> Boolean,
    manualSpeechTurnActive: () -> Boolean,
    ttsState: TtsPlaybackManager.TtsState,
    currentRenderMode: RenderMode,
    paginator: IPaginator?,
    pagerState: PagerState,
    ttsChapterIndex: Int?,
    isTwoPageSpread: Boolean = false,
    totalBookPageCount: Int = 0,
) {
    LaunchedEffect(follow, ttsState.sourceCfi, ttsState.startOffsetInSource, paginator, ttsChapterIndex, ttsState.chapterIndex) {
        if (!follow || currentRenderMode != RenderMode.PAGINATED) return@LaunchedEffect

        val cfi = ttsState.sourceCfi ?: return@LaunchedEffect
        val offset = ttsState.startOffsetInSource.takeIf { it != -1 } ?: return@LaunchedEffect
        val chapterIdx = ttsChapterIndex ?: return@LaunchedEffect
        // The paused chunk can outlive a turn until the service accepts the new start.
        if (!speechMatchesChapter(ttsState.chapterIndex, chapterIdx)) return@LaunchedEffect
        val pag = paginator ?: return@LaunchedEffect

        val targetPage = pag.findPageForCfiAndOffset(chapterIdx, cfi, offset)

        if (targetPage != null) {
            // In split view the pager speaks spreads: follow only when the
            // target book page is outside the visible spread.
            val targetPagerPage = if (isTwoPageSpread && totalBookPageCount > 0) {
                EpubPageSpread.bookPageToSpread(targetPage, totalBookPageCount, true)
            } else {
                targetPage
            }
            val isVisible = if (isTwoPageSpread && totalBookPageCount > 0) {
                targetPage in EpubPageSpread.visibleBookPages(
                    pagerState.currentPage,
                    totalBookPageCount,
                    true
                )
            } else {
                targetPage == pagerState.currentPage
            }
            if (!isVisible && !manualSpeechTurnActive() && beforeFollow(targetPagerPage)) {
                pagerState.scrollToPage(targetPagerPage)
            }
        }
    }
}
