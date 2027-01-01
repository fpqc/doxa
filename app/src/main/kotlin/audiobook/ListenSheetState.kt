package io.github.fpqc.doxa.audiobook

import io.github.fpqc.doxa.shared.SharedBookTtsListenState
import io.github.fpqc.doxa.shared.SharedListenAudioSource
import io.github.fpqc.doxa.shared.SharedTtsListenSavedProgress
import io.github.fpqc.doxa.shared.SharedTtsPlaybackSnapshot
import io.github.fpqc.doxa.shared.isOverlay
import io.github.fpqc.doxa.shared.toSharedBookTtsListenState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn

internal fun listenSheetState(
    scope: CoroutineScope,
    playbackState: Flow<SharedTtsPlaybackSnapshot>,
    preparedBook: Flow<BookTtsAudiobookUiState>,
    timer: Flow<Long>,
    sourceChoice: Flow<SharedListenAudioSource>,
    narration: Flow<ListenOverlayHost.OverlayUi>,
): StateFlow<SharedBookTtsListenState> {
    // Prepare the TTS fallback once per book, speech or timer update. A narration clock
    // tick can reuse it without a second subscription to the book and the sleep timer.
    val base = combine(
        playbackState.distinctUntilChanged(),
        preparedBook,
        timer,
    ) { playback, prepared, sleepTimerRemainingMs ->
        val tts = playback.toSharedBookTtsListenState(
            progress = prepared.savedProgress?.let { entity ->
                SharedTtsListenSavedProgress(
                    chapterIndex = entity.chapterIndex,
                    speechRate = entity.speechRate,
                    pitch = entity.pitch,
                )
            },
            preparedChapterCount = prepared.book?.chapters?.size ?: 0,
            sleepTimerRemainingMs = sleepTimerRemainingMs,
        )
        ListenSheetBase(tts, prepared)
    }
    return combine(base, sourceChoice, narration) { (tts, prepared), source, overlay ->
        if (!source.isOverlay()) return@combine tts
        val book = prepared.book
        if (book == null || !book.mediaOverlay.hasNarration) return@combine tts
        val isLiveOwner = overlay.book?.bookId == book.bookId
        val transcriptForThisBook = overlay.transcriptBookId == book.bookId
        // The host prepares one book at a time; a transcript or live session
        // for another book must never leak into this sheet.
        if (!isLiveOwner && !transcriptForThisBook) return@combine tts
        val liveChapter = overlay.progress?.chapterIndex
            ?: overlay.chapterIndex.takeIf { it in book.chapters.indices }
        val chapter = if (isLiveOwner && liveChapter != null) {
            liveChapter
        } else {
            overlay.transcriptChapterIndex.takeIf { it in book.chapters.indices }
                ?: prepared.savedProgress?.chapterIndex ?: 0
        }
        val live = isLiveOwner && overlay.playback.hasBook
        tts.copy(
            connected = live,
            bookId = book.bookId,
            isPlaying = live && overlay.playback.isPlaying,
            isLoading = live && overlay.playback.isLoading,
            chapterIndex = chapter.coerceIn(book.chapters.indices),
            chapterCount = book.chapters.size,
            chapterTitle = book.chapters.getOrNull(chapter)?.title,
            progressPercent = ((overlay.progress?.takeIf { isLiveOwner }?.progressPercent
                ?: prepared.savedProgress?.progressPercent ?: 0f) / 100f).coerceIn(0f, 1f),
            speechRate = overlay.playback.speed,
            sessionFinished = false,
            sessionEndedByStop = false,
            error = overlay.playback.error,
            chunkIndex = overlay.transcriptChunkIndex.takeIf { transcriptForThisBook } ?: -1,
            chunkCount = overlay.transcriptChunkCount.takeIf { transcriptForThisBook } ?: 0,
            transcriptChunks = overlay.transcriptChunks.takeIf { transcriptForThisBook } ?: emptyList(),
            transcriptStartIndex = overlay.transcriptStartIndex.takeIf { transcriptForThisBook } ?: 0,
        )
    }.stateIn(
        scope,
        SharingStarted.WhileSubscribed(replayExpirationMillis = 0),
        SharedBookTtsListenState(),
    )
}

private data class ListenSheetBase(
    val tts: SharedBookTtsListenState,
    val prepared: BookTtsAudiobookUiState,
)
