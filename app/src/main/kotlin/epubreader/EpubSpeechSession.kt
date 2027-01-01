package io.github.fpqc.doxa.epubreader

import android.net.Uri
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.IPaginator
import io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferences
import io.github.fpqc.doxa.tts.ReaderSpeechRequests
import io.github.fpqc.doxa.tts.TtsController
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsMode
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import java.io.File

/** Page starts, selected passages and Sync retargets share one request and pending source per book. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class EpubSpeechSession(
    private val bookId: String,
    private val layout: State<IPaginator?>,
    private val projection: State<ReaderSpeechBook?>,
    private val playback: State<TtsState>,
) {
    val permission = PendingSpeechPermission()
    val sync = ReadAloudSyncController()
    var pendingSource by mutableStateOf<Int?>(null)
        private set

    fun ended() { pendingSource = null }

    fun begin(request: Long, target: SpeechPosition?) {
        if (target != null) sync.dispatch(SyncEvent.Start(target))
        sync.trackStart(request)
    }

    // A page can land in a later chapter after a silent spread. A selection has an explicit source.
    suspend inline fun resolve(
        request: Long, selection: Int?, current: () -> Boolean,
        prepare: () -> EpubSpeechStart?,
    ): EpubSpeechStart? {
        if (!ReaderSpeechRequests.valid(request) || !current()) return null
        val start = prepare() ?: return null
        if (!ReaderSpeechRequests.valid(request) || !current()) return null
        pendingSource = selection ?: start.chunks[start.index].sourceIndex ?: return null
        return start
    }

    fun canRetarget(title: String): Boolean {
        val current = playback.value
        return current.isReaderSpeechFor(bookId, title) && !current.sessionEndedByStop && !current.sessionFinished
    }

    suspend fun submit(
        request: Long, paginator: BookPaginator, chapter: Int, page: Int?, cfi: String?, offset: Int,
        whole: Boolean, preferences: ReaderTtsReplacementPreferences, mode: TtsMode,
        book: EpubBook, cover: String?, player: TtsController, paused: Boolean = false,
    ): Boolean {
        val speech = projection.value ?: return false
        val selection = page == null
        val start = resolve(request, chapter.takeIf { selection }, current = {
            layout.value === paginator && speech.paginator === paginator && projection.value === speech
        }) {
            val result = speech.start(request, chapter, page, cfi, offset, whole, preferences, bookId, mode == TtsMode.BASE)
            if (selection && whole && !canRetarget(book.title)) return false
            result
        } ?: return false
        val source = pendingSource ?: return false
        player.start(
            readerRequest = request,
            startPaused = paused,
            chunks = start.chunks,
            bookTitle = book.title,
            chapterTitle = start.chunks[start.index].sectionTitle ?: book.chapters.getOrNull(source)?.title,
            coverImageUri = cover?.let { Uri.fromFile(File(it)).toString() },
            bookId = bookId,
            chapterIndex = source,
            totalChapters = book.chapters.size,
            startChunkIndex = start.index,
            ttsMode = mode,
            playbackSource = "READER",
        )
        return true
    }
}
