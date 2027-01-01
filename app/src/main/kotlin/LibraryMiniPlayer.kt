package io.github.fpqc.doxa

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.audiobook.AudiobookController
import io.github.fpqc.doxa.audiobook.AudiobookPlaybackState
import io.github.fpqc.doxa.audiobook.BookTtsListeningProgressEntity
import io.github.fpqc.doxa.audiobook.ListenOverlayHost
import io.github.fpqc.doxa.data.AudiobookWithParts
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.tts.TtsController
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun LibraryMiniPlayer(
    books: List<RecentFileItem>,
    checkpoints: List<BookTtsListeningProgressEntity>,
    audiobooks: List<AudiobookWithParts>,
    audiobookController: AudiobookController,
    speechController: TtsController,
    imported: State<AudiobookPlaybackState>,
    speech: State<TtsState>,
    onExpand: (AudiobookUiItem) -> Unit,
) {
    // Publisher narration outlives the player sheet. A missing row must still
    // fall through to the next available player during a library refresh.
    val context = LocalContext.current
    val host = remember(context) { ListenOverlayHost.get(context.applicationContext) }
    val overlay by host.playback.collectAsStateWithLifecycle()
    val overlayBook by host.book.collectAsStateWithLifecycle()
    val narration = overlayBook?.takeIf { overlay.hasBook }
    if (narration != null) {
        val chapter by host.chapterIndex.collectAsStateWithLifecycle()
        val progress by host.progress.collectAsStateWithLifecycle()
        val item = rememberNarratedBook(
            books, checkpoints, narration.bookId, progress,
            chapter = "Narration · Chapter ${chapter.coerceAtLeast(0) + 1}",
            narrator = narration.mediaOverlay.narrator ?: "Publisher narration",
        )
        if (item != null) {
            AudiobookMiniPlayer(
                item = item,
                isPlaying = overlay.isPlaying,
                progress = item.progress,
                onTogglePlay = { host.toggle() },
                onExpand = { onExpand(item) },
                onStop = { host.stop() },
            )
            return
        }
    }

    val tts = speech.value
    val speechId = tts.bookId
    if (tts.playbackSource == "AUDIOBOOK_TTS" && speechId != null) {
        val item = rememberNarratedBook(
            books, checkpoints, speechId, null,
            chapter = tts.chapterTitle ?: "Listening with TTS",
        )
        if (item != null) {
            AudiobookMiniPlayer(
                item = item,
                isPlaying = tts.isPlaying,
                progress = item.progress,
                onTogglePlay = {
                    val current = speech.value
                    if (current.isPlaying || current.isLoading) speechController.pause() else speechController.resume()
                },
                onExpand = { onExpand(item) },
                onStop = speechController::stop,
            )
            return
        }
    }

    val playback = imported.value
    val id = playback.bookId ?: return
    val item = remember(audiobooks, id) { audiobooks.firstOrNull { it.audiobook.bookId == id }?.toUiItem() } ?: return
    AudiobookMiniPlayer(
        item = item,
        isPlaying = playback.isPlaying,
        progress = if (playback.durationMs > 0L) playback.positionMs.toFloat() / playback.durationMs else item.progress,
        onTogglePlay = audiobookController::togglePlay,
        onExpand = { onExpand(item) },
        onStop = audiobookController::stop,
    )
}

@Composable
internal fun rememberNarratedBook(
    books: List<RecentFileItem>,
    checkpoints: List<BookTtsListeningProgressEntity>,
    bookId: String,
    liveProgress: BookTtsListeningProgressEntity?,
    chapter: String,
    narrator: String? = null,
): AudiobookUiItem? {
    val book = remember(books, bookId) { books.firstOrNull { it.bookId == bookId } } ?: return null
    val progress = liveProgress?.takeIf { it.bookId == bookId }
        ?: remember(checkpoints, bookId) { checkpoints.firstOrNull { it.bookId == bookId } }
    return remember(book, progress, chapter, narrator) {
        val item = book.toTtsAudiobookUiItem(progress)
        item.copy(chapter = chapter, narrator = narrator ?: item.narrator)
    }
}
