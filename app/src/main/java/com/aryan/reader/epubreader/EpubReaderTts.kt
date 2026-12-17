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
package com.aryan.reader.epubreader

import com.aryan.reader.paginatedreader.speechMatchesChapter
import com.aryan.reader.tts.ReaderSpeechRequests

import android.content.Context
import android.net.Uri
import android.os.Build
import timber.log.Timber
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.core.content.edit
import androidx.media3.common.util.UnstableApi
import com.aryan.reader.RenderMode
import com.aryan.reader.epub.EpubChapter
import com.aryan.reader.paginatedreader.BookPaginator
import com.aryan.reader.paginatedreader.EpubPageSpread
import com.aryan.reader.paginatedreader.IPaginator
import com.aryan.reader.shared.ReaderTtsReplacementPreferences
import com.aryan.reader.shared.ReaderTtsChainDecision
import com.aryan.reader.shared.decideReaderTtsChain
import com.aryan.reader.tts.TtsController
import com.aryan.reader.tts.TtsPlaybackManager
import com.aryan.reader.tts.TtsPlaybackManager.TtsMode
import com.aryan.reader.withTtsReplacements
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private const val TTS_MODE_KEY = "tts_mode"

@Suppress("unused")
@OptIn(UnstableApi::class)
fun saveTtsMode(context: Context, mode: TtsMode) {
    val prefs = context.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
    prefs.edit { putString(TTS_MODE_KEY, mode.name) }
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@OptIn(UnstableApi::class)
@Composable
fun TtsSessionObserver(
    syncActive: () -> Boolean,
    ttsState: TtsPlaybackManager.TtsState,
    ttsController: TtsController,
    currentRenderMode: RenderMode,
    chapters: List<EpubChapter>,
    epubBookTitle: String,
    coverImagePath: String?,
    paginator: IPaginator?,
    pagerState: PagerState,
    ttsChapterIndex: Int?,
    onTtsChapterIndexChange: (Int?) -> Unit,
    onNavigateToChapter: (Int) -> Unit,
    scope: CoroutineScope,
    currentTtsMode: TtsMode,
    getAuthToken: suspend () -> String?,
    locatorConverter: com.aryan.reader.paginatedreader.LocatorConverter, // NEW
    epubBook: com.aryan.reader.epub.EpubBook, // NEW
    ttsReplacementPreferences: ReaderTtsReplacementPreferences,
    ttsReplacementBookId: String?,
    isTwoPageSpread: Boolean = false,
    totalBookPageCount: Int = 0
) {
    val syncing = rememberUpdatedState(syncActive)
    val currentRenderModeState = rememberUpdatedState(currentRenderMode)
    val ttsChapterIndexState = rememberUpdatedState(ttsChapterIndex)
    val chaptersState = rememberUpdatedState(chapters)
    val paginatorState = rememberUpdatedState(paginator)
    val pagerStateState = rememberUpdatedState(pagerState)
    val onNavigateToChapterState = rememberUpdatedState(onNavigateToChapter)
    val onTtsChapterIndexChangeState = rememberUpdatedState(onTtsChapterIndexChange)
    val locatorConverterState = rememberUpdatedState(locatorConverter) // NEW
    val epubBookState = rememberUpdatedState(epubBook) // NEW
    val ttsReplacementPreferencesState = rememberUpdatedState(ttsReplacementPreferences)
    val ttsReplacementBookIdState = rememberUpdatedState(ttsReplacementBookId)
    val isTwoPageSpreadState = rememberUpdatedState(isTwoPageSpread)
    val totalBookPageCountState = rememberUpdatedState(totalBookPageCount)

    DisposableEffect(ttsController) {
        val job = scope.launch {
            var wasPlaying = false
            // Chapter completion is an event counter, not an edge on `sessionFinished`: the
            // counter survives the continuation start, so a coalesced or late state emission
            // (this collector sees a 150 ms-polled projection of the service state) can no
            // longer lose a hand-off and leave read-aloud silently stopped at a chapter change.
            var handledCompletionCount = ttsController.ttsState.value.completionCount

            ttsController.ttsState.collect { currentState ->
                val isPlaying = currentState.isPlaying
                val sessionFinished = currentState.sessionFinished
                val sessionEndedByStop = currentState.sessionEndedByStop
                val isReaderSource = currentState.playbackSource == "READER" &&
                    (currentState.bookId == null || currentState.bookId == ttsReplacementBookIdState.value)
                val completionCount = currentState.completionCount

                // A fresh (non-continued) session restarts the count; follow it down so the
                // next completions of this session are still seen as new events.
                if (completionCount < handledCompletionCount) handledCompletionCount = completionCount

                if (isReaderSource) {
                    if (completionCount > handledCompletionCount) {
                        handledCompletionCount = completionCount
                        val request = currentState.completionRequest?.takeIf(ReaderSpeechRequests::valid) ?: return@collect
                        Timber.tag("TTS_CHAPTER_CHANGE_DIAG").i(
                            "TTS finished chapter naturally (completion=$completionCount). Checking for next content."
                        )

                        if (currentRenderModeState.value == RenderMode.VERTICAL_SCROLL) {
                            handleVerticalAutoAdvance(
                                request = request,
                                currentTtsChapterIndex = ttsChapterIndexState.value,
                                onNavigateToNextChapter = { nextIndex ->
                                    onNavigateToChapterState.value(nextIndex)
                                },
                                onUpdateTtsChapter = onTtsChapterIndexChangeState.value,
                                onStopTts = { onTtsChapterIndexChangeState.value(null) },
                                chapters = chaptersState.value,
                                currentTtsMode = currentTtsMode,
                                epubBookTitle = epubBookTitle,
                                coverImagePath = coverImagePath,
                                getAuthToken = getAuthToken,
                                ttsController = ttsController,
                                scope = this,
                                locatorConverter = locatorConverterState.value,
                                epubBook = epubBookState.value,
                                ttsReplacementPreferences = ttsReplacementPreferencesState.value,
                                ttsReplacementBookId = ttsReplacementBookIdState.value
                            )
                        } else if (currentRenderModeState.value == RenderMode.PAGINATED) {
                            handlePaginatedAutoAdvance(
                                syncActive = { syncing.value() },
                                request = request,
                                ttsController = ttsController,
                                paginator = paginatorState.value,
                                pagerState = pagerStateState.value,
                                chapters = chaptersState.value,
                                currentTtsChapterIndex = ttsChapterIndexState.value,
                                epubBookTitle = epubBookTitle,
                                coverImagePath = coverImagePath,
                                onUpdateTtsChapter = onTtsChapterIndexChangeState.value,
                                scope = this,
                                ttsMode = currentTtsMode,
                                getAuthToken = getAuthToken,
                                ttsReplacementPreferences = ttsReplacementPreferencesState.value,
                                ttsReplacementBookId = ttsReplacementBookIdState.value,
                                isTwoPageSpread = isTwoPageSpreadState.value,
                                totalBookPageCount = totalBookPageCountState.value
                            )
                        }
                    } else if (wasPlaying && !isPlaying && !sessionFinished) {
                        if (sessionEndedByStop) {
                            Timber.tag("TTS_CHAPTER_CHANGE_DIAG").d("TTS stopped by user/stop command.")
                            onTtsChapterIndexChangeState.value(null)
                        }
                    }
                }

                wasPlaying = isPlaying
            }
        }

        onDispose {
            job.cancel()
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun TtsHighlightHandler(
    beforeFollow: suspend (Int) -> Boolean,
    manualSpeechTurnActive: () -> Boolean,
    ttsState: TtsPlaybackManager.TtsState,
    currentRenderMode: RenderMode,
    paginator: IPaginator?,
    pagerState: PagerState,
    ttsChapterIndex: Int?,
    scope: CoroutineScope,
    isTwoPageSpread: Boolean = false,
    totalBookPageCount: Int = 0,
) {
    LaunchedEffect(ttsState.sourceCfi, ttsState.startOffsetInSource, paginator, ttsChapterIndex, ttsState.chapterIndex) {
        if (currentRenderMode != RenderMode.PAGINATED) return@LaunchedEffect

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

// --- Internal Helper Functions ---

@OptIn(UnstableApi::class)
private fun handleVerticalAutoAdvance(
    request: Long,
    currentTtsChapterIndex: Int?,
    onNavigateToNextChapter: (Int) -> Unit,
    onUpdateTtsChapter: (Int?) -> Unit,
    onStopTts: () -> Unit,
    chapters: List<EpubChapter>,
    currentTtsMode: TtsMode,
    epubBookTitle: String,
    coverImagePath: String?,
    getAuthToken: suspend () -> String?,
    ttsController: TtsController,
    scope: CoroutineScope,
    locatorConverter: com.aryan.reader.paginatedreader.LocatorConverter,
    epubBook: com.aryan.reader.epub.EpubBook,
    ttsReplacementPreferences: ReaderTtsReplacementPreferences,
    ttsReplacementBookId: String?
) {
    val completedChapter = currentTtsChapterIndex ?: return

    scope.launch {
        // Retried once when nothing could be planned yet: pagination/chunk loading can still be
        // settling at the instant a chapter ends, and treating that as "the book is over" is
        // what made read-aloud stop at chapter boundaries.
        var attempt = 0
        while (true) {
            if (!ReaderSpeechRequests.valid(request)) return@launch
            val startedChapter = startNextVerticalTtsChapter(
                request = request,
                fromChapterIndex = completedChapter,
                chapters = chapters,
                currentTtsMode = currentTtsMode,
                epubBookTitle = epubBookTitle,
                coverImagePath = coverImagePath,
                getAuthToken = getAuthToken,
                ttsController = ttsController,
                locatorConverter = locatorConverter,
                epubBook = epubBook,
                ttsReplacementPreferences = ttsReplacementPreferences,
                ttsReplacementBookId = ttsReplacementBookId,
                onUpdateTtsChapter = onUpdateTtsChapter,
                onNavigateToNextChapter = onNavigateToNextChapter
            )
            if (startedChapter != null) return@launch

            when (val decision = decideReaderTtsChain(
                completedChapterIndex = completedChapter,
                chapterCount = chapters.size,
                plannedChapterIndex = null,
                attempt = attempt
            )) {
                is ReaderTtsChainDecision.Retry -> {
                    attempt += 1
                    Timber.tag("TTS_CHAPTER_CHANGE_DIAG").d(
                        "Vertical: No chapter planned after $completedChapter yet. Retrying in ${decision.delayMillis}ms."
                    )
                    delay(decision.delayMillis)
                }
                else -> {
                    Timber.tag("TTS_CHAPTER_CHANGE_DIAG").d("Vertical: Reached end of book or no more valid content.")
                    onStopTts()
                    return@launch
                }
            }
        }
    }
}

/** Starts the first chapter after [fromChapterIndex] that has text. Null when none did. */
@OptIn(UnstableApi::class)
private suspend fun startNextVerticalTtsChapter(
    request: Long,
    fromChapterIndex: Int,
    chapters: List<EpubChapter>,
    currentTtsMode: TtsMode,
    epubBookTitle: String,
    coverImagePath: String?,
    getAuthToken: suspend () -> String?,
    ttsController: TtsController,
    locatorConverter: com.aryan.reader.paginatedreader.LocatorConverter,
    epubBook: com.aryan.reader.epub.EpubBook,
    ttsReplacementPreferences: ReaderTtsReplacementPreferences,
    ttsReplacementBookId: String?,
    onUpdateTtsChapter: (Int?) -> Unit,
    onNavigateToNextChapter: (Int) -> Unit,
): Int? {
    var nextIdx = fromChapterIndex + 1
    while (nextIdx < chapters.size) {
        Timber.tag("TTS_CHAPTER_CHANGE_DIAG").d("Vertical: Trying chapter $nextIdx natively.")
        val nativeChunks = locatorConverter.getTtsChunksForChapter(epubBook, nextIdx)

        if (!nativeChunks.isNullOrEmpty()) {
            val token = getAuthToken()

            onUpdateTtsChapter(nextIdx)

            if (!ReaderSpeechRequests.valid(request)) return null
            ttsController.start(
                readerRequest = request,
                chunks = nativeChunks.withTtsReplacements(ttsReplacementPreferences, ttsReplacementBookId),
                bookTitle = epubBookTitle,
                chapterTitle = chapters.getOrNull(nextIdx)?.title,
                coverImageUri = coverImagePath?.let { Uri.fromFile(File(it)).toString() },
                bookId = ttsReplacementBookId,
                chapterIndex = nextIdx,
                totalChapters = chapters.size,
                continueSession = true,
                ttsMode = currentTtsMode,
                playbackSource = "READER",
                authToken = token
            )

            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                onNavigateToNextChapter(nextIdx)
            }
            return nextIdx
        } else {
            Timber.tag("TTS_CHAPTER_CHANGE_DIAG").d("Vertical: Chapter $nextIdx is empty natively. Skipping to next.")
            nextIdx++
        }
    }
    return null
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@OptIn(UnstableApi::class)
private fun handlePaginatedAutoAdvance(
    syncActive: () -> Boolean,
    request: Long,
    ttsController: TtsController,
    paginator: IPaginator?,
    pagerState: PagerState,
    chapters: List<EpubChapter>,
    currentTtsChapterIndex: Int?,
    epubBookTitle: String,
    coverImagePath: String?,
    onUpdateTtsChapter: (Int?) -> Unit,
    scope: CoroutineScope,
    ttsMode: TtsMode,
    getAuthToken: suspend () -> String?,
    ttsReplacementPreferences: ReaderTtsReplacementPreferences,
    ttsReplacementBookId: String?,
    isTwoPageSpread: Boolean = false,
    totalBookPageCount: Int = 0
) {
    val completedChapter = currentTtsChapterIndex ?: run {
        onUpdateTtsChapter(null)
        return
    }
    if (completedChapter >= chapters.size - 1 && !syncActive()) {
        onUpdateTtsChapter(null)
        return
    }
    Timber.tag("TTS_CHAPTER_CHANGE_DIAG").d("Paginated: Searching for next TTS content...")

    scope.launch {
        val bookPaginator = paginator as? BookPaginator
        if (bookPaginator == null) {
            onUpdateTtsChapter(null)
            return@launch
        }

        var after = completedChapter
        val following = syncActive()
        if (following) {
            val target = bookPaginator.nextSpeechChapter(
                completedChapter, chapters.size, isTwoPageSpread,
                current = { pagerState.currentPage },
                active = { ReaderSpeechRequests.valid(request) && syncActive() },
                show = { pagerState.scrollToPage(it) }
            )
            if (!ReaderSpeechRequests.valid(request) || !syncActive()) return@launch
            if (target == null) {
                onUpdateTtsChapter(null)
                return@launch
            }
            after = target - 1
        }

        // A chapter that cannot be paginated yet returns no chunks. Retry instead of ending the
        // session: the plan is usually ready a moment later, and stopping was the reported
        // "read-aloud stops when it changes chapter".
        var attempt = 0
        while (true) {
            if (!ReaderSpeechRequests.valid(request)) return@launch
            val startedChapter = startNextPaginatedTtsChapter(
                request = request,
                ttsController = ttsController,
                bookPaginator = bookPaginator,
                pagerState = pagerState,
                chapters = chapters,
                fromChapterIndex = after,
                alreadyPositioned = following,
                epubBookTitle = epubBookTitle,
                coverImagePath = coverImagePath,
                onUpdateTtsChapter = onUpdateTtsChapter,
                scope = scope,
                ttsMode = ttsMode,
                getAuthToken = getAuthToken,
                ttsReplacementPreferences = ttsReplacementPreferences,
                ttsReplacementBookId = ttsReplacementBookId,
                isTwoPageSpread = isTwoPageSpread,
                totalBookPageCount = totalBookPageCount
            )
            if (startedChapter != null) return@launch

            when (val decision = decideReaderTtsChain(
                completedChapterIndex = completedChapter,
                chapterCount = chapters.size,
                plannedChapterIndex = null,
                attempt = attempt
            )) {
                is ReaderTtsChainDecision.Retry -> {
                    attempt += 1
                    Timber.tag("TTS_CHAPTER_CHANGE_DIAG").d(
                        "Paginated: No chapter planned after $completedChapter yet. Retrying in ${decision.delayMillis}ms."
                    )
                    delay(decision.delayMillis)
                }
                else -> {
                    Timber.tag("TTS_CHAPTER_CHANGE_DIAG").d("Paginated: No more content found.")
                    onUpdateTtsChapter(null)
                    return@launch
                }
            }
        }
    }
}

/** Starts the first chapter after [fromChapterIndex] that has chunks. Null when none did. */
@OptIn(UnstableApi::class)
private suspend fun startNextPaginatedTtsChapter(
    alreadyPositioned: Boolean,
    request: Long,
    ttsController: TtsController,
    bookPaginator: BookPaginator,
    pagerState: PagerState,
    chapters: List<EpubChapter>,
    fromChapterIndex: Int,
    epubBookTitle: String,
    coverImagePath: String?,
    onUpdateTtsChapter: (Int?) -> Unit,
    scope: CoroutineScope,
    ttsMode: TtsMode,
    getAuthToken: suspend () -> String?,
    ttsReplacementPreferences: ReaderTtsReplacementPreferences,
    ttsReplacementBookId: String?,
    isTwoPageSpread: Boolean,
    totalBookPageCount: Int,
): Int? {
    var chapterToTry = fromChapterIndex + 1
    while (chapterToTry < chapters.size) {
        val targetPage = bookPaginator.chapterStartPageIndices[chapterToTry]
        val targetPagerPage = if (isTwoPageSpread && totalBookPageCount > 0 && targetPage != null) {
            EpubPageSpread.bookPageToSpread(targetPage, totalBookPageCount, true)
        } else {
            targetPage
        }
        if (!alreadyPositioned && targetPagerPage != null && pagerState.currentPage != targetPagerPage) {
            // Fire-and-forget scroll without frame blocking.
            scope.launch { if (ReaderSpeechRequests.valid(request)) pagerState.scrollToPage(targetPagerPage) }
        }

        val nextChapterChunks = bookPaginator.getTtsChunksForChapter(chapterToTry)

        if (!nextChapterChunks.isNullOrEmpty()) {
            Timber.tag("TTS_CHAPTER_CHANGE_DIAG").d("Paginated: Found content in chapter $chapterToTry. Starting.")
            onUpdateTtsChapter(chapterToTry)

            val chapterTitle = chapters.getOrNull(chapterToTry)?.title
            val coverUriString = coverImagePath?.let { Uri.fromFile(File(it)).toString() }
            val token = getAuthToken()

            if (!ReaderSpeechRequests.valid(request)) return null
            ttsController.start(
                readerRequest = request,
                chunks = nextChapterChunks.withTtsReplacements(ttsReplacementPreferences, ttsReplacementBookId),
                bookTitle = epubBookTitle,
                chapterTitle = chapterTitle,
                coverImageUri = coverUriString,
                bookId = ttsReplacementBookId,
                chapterIndex = chapterToTry,
                totalChapters = chapters.size,
                continueSession = true,
                ttsMode = ttsMode,
                playbackSource = "READER",
                authToken = token
            )
            return chapterToTry
        } else {
            Timber.tag("TTS_CHAPTER_CHANGE_DIAG").d("Paginated: Chapter $chapterToTry is empty. Skipping.")
            chapterToTry++
        }
    }
    return null
}
