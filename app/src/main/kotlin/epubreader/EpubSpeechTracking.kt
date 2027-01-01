package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.LocatorConverter
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import timber.log.Timber

/** The current sentence owns a lookup until playback changes or the reader detaches.
 * Use filtered state in composition. Read the exact word only when saving or returning. */
internal class EpubSpeechTracking(
    private val session: EpubSpeechSession,
    val follow: EpubSpeechFollow,
    val book: EpubBook,
    private val converter: LocatorConverter,
    private val position: EpubBookPosition,
) {
    private val live get() = session.playback.value

    fun returnChapter(state: TtsState, blocked: Boolean) =
        state.returnChapter(session.bookId, book.title, session.pendingSource, follow.syncState.value, blocked)

    suspend fun locator(chapter: Int, cfi: String) = converter.getLocatorFromCfi(book, chapter, cfi)

    suspend fun save(layout: EpubLayoutSession, reason: String) {
        resolve(layout, live, null, reason)
    }

    private suspend fun resolve(
        layout: EpubLayoutSession, start: TtsState, request: EpubSpeechFollow.Request?, reason: String,
    ): EpubSpeechPosition? {
        if (!start.isReaderSpeechFor(session.bookId, book.title)) return null
        fun current() = (request == null || request.current) && follow.currentFor(start, live)
        val point = start.resolveEpubSpeechPosition(session.pendingSource, ::locator) ?: return null
        currentCoroutineContext().ensureActive()
        if (!current()) return null
        position.resolve(layout, point.locator, point.cfi) {
            val offset = converter.getTextOffset(book, point.locator)
            currentCoroutineContext().ensureActive()
            if (!current()) return null
            offset
        }
        Timber.tag("TTS_CHAPTER_CHANGE_DIAG").d("Speech position reason=%s chapter=%s offset=%s", reason, point.chapter, point.offset)
        return point
    }

    @Composable
    fun FollowVertical(state: TtsState, viewport: EpubViewport) {
        val vertical = viewport.currentRenderMode == RenderMode.VERTICAL_SCROLL
        val chapter = state.chapterIndex ?: session.pendingSource
        LaunchedEffect(
            this, vertical, follow.syncState.value, follow.viewport, chapter,
            state.bookId, state.bookTitle, state.playbackSource, state.sessionEndedByStop,
            state.currentText, state.sourceCfi, state.startOffsetInSource,
        ) {
            if (vertical && chapter != null) followSentence(state, chapter, viewport)
        }
    }

    suspend fun followSentence(state: TtsState, chapter: Int, viewport: EpubViewport) {
        if (!state.isReaderSpeechFor(session.bookId, book.title) ||
            state.currentText.isNullOrBlank() || !follow.currentFor(state, live)) return
        val cfi = state.sourceCfi?.takeIf { it.isNotBlank() } ?: return
        val offset = state.startOffsetInSource.takeIf { it >= 0 } ?: return
        val base = converter.getLocatorFromCfi(book, chapter, cfi, session.bookId) ?: return
        currentCoroutineContext().ensureActive()
        if (!follow.currentFor(state, live) || viewport.currentRenderMode != RenderMode.VERTICAL_SCROLL) return
        // Vertical flow loads missing blocks by locator. A fallback page would be ignored
        // and could force pagination of a whole chapter for an already visible sentence.
        viewport.requestNativeVerticalLocatorScroll(base.copy(charOffset = offset), keepVisible = true)
    }

    @Composable
    fun Locate(state: TtsState, viewport: EpubViewport, navigation: EpubReaderNavigationState) {
        val active = state.isReaderSpeechFor(session.bookId, book.title) && !state.sessionEndedByStop
        LaunchedEffect(this, active) {
            if (active) follow.restore()
        }

        val pending = follow.pending
        val mode = viewport.currentRenderMode
        val paginator = viewport.paginator as? BookPaginator
        val ready = viewport.layout.initialized
        LaunchedEffect(
            this, pending, active, follow.syncState.value, follow.viewport, mode, paginator, ready,
            state.bookId, state.bookTitle, state.chapterIndex, session.pendingSource,
            state.playbackSource, state.sourceCfi, state.startOffsetInSource,
        ) {
            val request = pending ?: return@LaunchedEffect
            if (!request.current || !active) {
                request.finish()
                return@LaunchedEffect
            }
            val start = live
            if (!request.currentFor(state, start)) return@LaunchedEffect
            val point = resolve(viewport.layout, start, request, request.reason.name) ?: return@LaunchedEffect
            if (paginator == null || (mode == RenderMode.PAGINATED && !ready)) return@LaunchedEffect
            val page = paginator.resolveJumpPage(point.locator, point.chapter)?.page ?: return@LaunchedEffect
            currentCoroutineContext().ensureActive()
            if (!request.currentFor(start, live) || mode != viewport.currentRenderMode || paginator !== viewport.paginator) return@LaunchedEffect
            navigation.navigatingToPosition {
                when (mode) {
                    RenderMode.VERTICAL_SCROLL -> viewport.requestNativeVerticalLocatorScroll(point.locator, page, point.chapter)
                    RenderMode.PAGINATED -> viewport.paginatedPagerState.scrollToPage(viewport.bookPageToSpread(page))
                }
            }
            request.finish()
        }
    }
}
