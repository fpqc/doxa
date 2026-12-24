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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.LocatorConverter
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
    val targetPagerPage = resolveTtsFollowTargetSpread(
        follow, currentRenderMode, ttsState, paginator, ttsChapterIndex, isTwoPageSpread, totalBookPageCount,
    )
    // Words on the same spread must not restart an illustration dwell.
    LaunchedEffect(follow, currentRenderMode, targetPagerPage, paginator, pagerState) {
        if (!follow || currentRenderMode != RenderMode.PAGINATED) return@LaunchedEffect
        val target = targetPagerPage ?: return@LaunchedEffect
        val isVisible = pagerState.currentPage == target
        if (!isVisible && !manualSpeechTurnActive() && beforeFollow(target)) {
            pagerState.scrollToPage(target)
        }
    }
}

@OptIn(UnstableApi::class)
internal fun activeSpeechPosition(ttsState: TtsPlaybackManager.TtsState): Pair<String, Int>? {
    val wordCfi = ttsState.currentWordSourceCfi?.takeIf { it.isNotBlank() }
    val wordOffset = ttsState.currentWordStartOffset.takeIf { it >= 0 }
    if (wordCfi != null && wordOffset != null) return wordCfi to wordOffset
    val chunkCfi = ttsState.sourceCfi?.takeIf { it.isNotBlank() }
    val chunkOffset = ttsState.startOffsetInSource.takeIf { it >= 0 }
    if (chunkCfi != null && chunkOffset != null) return chunkCfi to chunkOffset
    return null
}

@OptIn(UnstableApi::class)
internal fun resolveTtsFollowTargetSpread(
    follow: Boolean,
    renderMode: RenderMode,
    ttsState: TtsPlaybackManager.TtsState,
    paginator: IPaginator?,
    ttsChapterIndex: Int?,
    isTwoPageSpread: Boolean,
    totalBookPageCount: Int,
): Int? {
    if (!follow || renderMode != RenderMode.PAGINATED) return null
    val (cfi, offset) = activeSpeechPosition(ttsState) ?: return null
    val chapterIdx = ttsChapterIndex ?: return null
    if (!speechMatchesChapter(ttsState.chapterIndex, chapterIdx)) return null
    val pag = paginator ?: return null
    val targetPage = pag.findPageForCfiAndOffset(chapterIdx, cfi, offset) ?: return null
    return (pag as? BookPaginator)?.spreads
        ?.bookPageToSpread(targetPage, totalBookPageCount, isTwoPageSpread) ?: targetPage
}

@OptIn(UnstableApi::class)
@Composable
internal fun TtsVerticalFollowEffect(
    isNativeVerticalMode: Boolean,
    followsSpeech: Boolean,
    isActiveReaderTts: Boolean,
    ttsState: TtsPlaybackManager.TtsState,
    activeTtsChapterIndex: Int?,
    epubBook: EpubBook,
    bookId: String?,
    locatorConverter: LocatorConverter,
    paginator: IPaginator?,
    onLog: (String) -> Unit,
    requestVerticalLocatorScroll: (Locator, Int?, Int) -> Unit,
) {
    val active = activeSpeechPosition(ttsState)
    var cachedKey by remember(bookId, paginator) { mutableStateOf<Pair<Int, String>?>(null) }
    var cachedTarget by remember(bookId, paginator) { mutableStateOf<Pair<Locator, Int?>?>(null) }
    LaunchedEffect(
        isNativeVerticalMode, followsSpeech, isActiveReaderTts, active?.first, active?.second,
        activeTtsChapterIndex, ttsState.chapterIndex,
    ) {
        if (!isNativeVerticalMode || !followsSpeech || !isActiveReaderTts || ttsState.currentText.isNullOrBlank()) {
            return@LaunchedEffect
        }
        activeTtsChapterIndex ?: return@LaunchedEffect
        if (!speechMatchesChapter(ttsState.chapterIndex, activeTtsChapterIndex)) return@LaunchedEffect
        val (cfi, offset) = active ?: return@LaunchedEffect
        val key = activeTtsChapterIndex to cfi
        val (baseLocator, fallbackPage) = cachedTarget?.takeIf { cachedKey == key } ?: run {
            val locator = locatorConverter.getLocatorFromCfi(epubBook, activeTtsChapterIndex, cfi, bookId)
            if (locator == null) {
                onLog("Could not resolve speech CFI $cfi in chapter $activeTtsChapterIndex")
                return@LaunchedEffect
            }
            val book = paginator as? BookPaginator
            val page = book?.findStablePageForLocator(locator.copy(charOffset = offset))
                ?: book?.findStableSpineStartPage(activeTtsChapterIndex)
            cachedKey = key
            (locator to page).also { cachedTarget = it }
        }
        requestVerticalLocatorScroll(baseLocator.copy(charOffset = offset), fallbackPage, activeTtsChapterIndex)
    }
}
