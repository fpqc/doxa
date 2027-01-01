package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.PlaybackHandoff
import io.github.fpqc.doxa.PlaybackHost
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.audiobook.ListenOverlayHost
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.IPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.LocatorConverter
import io.github.fpqc.doxa.paginatedreader.ReadingSpreads
import io.github.fpqc.doxa.shared.reader.SharedMediaOverlayPlaybackState
import io.github.fpqc.doxa.shared.reader.SharedMediaOverlaySession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import timber.log.Timber

@Composable
internal fun rememberEpubNarration(
    bookId: String,
    book: EpubBook,
    uri: Uri?,
    paginator: State<IPaginator?>,
    chapter: State<Int>,
): EpubNarration? {
    val archive = remember(uri, book.fileName) { mediaOverlayArchiveFile(uri?.toString()) }
    val session = rememberEpubMediaOverlaySession(
        bookId, book.title, book.mediaOverlays.narrator, book.mediaOverlays.totalDurationMs,
        book.mediaOverlays, book.chapters, archive,
    ) { paginator.value?.getChapterTextBlocks(it) } ?: return null

    // A replacement gets a fresh collector, projection and play job, even under the same book ID.
    return key(session) {
        DisposableEffect(session) {
            val release = PlaybackHandoff.register(PlaybackHost.NARRATION) { session.stop() }
            onDispose { release() }
        }
        val engine = session.engine.state
        val controls = remember { engine.distinctUntilChanged(::sameReaderNarration) }
        val playback = controls.collectAsStateWithLifecycle(initialValue = engine.value)
        val scope = rememberCoroutineScope()
        remember { EpubNarration(session, playback, scope, chapter.value) }
    }
}

internal class EpubNarration(
    val session: SharedMediaOverlaySession,
    playback: State<SharedMediaOverlayPlaybackState>,
    private val scope: CoroutineScope,
    chapter: Int,
) {
    val controls by playback
    val active by derivedStateOf { controls.hasBook }
    private val follow = NarrationFollow(chapter)
    val projection get() = follow.projection.takeIf { active }

    fun toggle(
        context: Context,
        chapter: Int,
        locator: Locator?,
        unavailable: () -> Unit,
    ) {
        if (active) return session.stop()
        PlaybackHandoff.claim(PlaybackHost.NARRATION)
        val command = PlaybackHandoff.version
        ListenOverlayHost.get(context).stop()
        scope.launch {
            if (PlaybackHandoff.version != command) return@launch
            val started = try {
                session.start(chapter, locator.narrationOffset(chapter))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag("MediaOverlayDiag").e(e, "Narration could not start")
                false
            }
            if (!started) unavailable()
        }
    }

    @Composable
    fun Follow(
        chapter: MutableIntState,
        locator: State<Locator?>,
        bookId: String,
        book: EpubBook,
        converter: LocatorConverter,
        mode: RenderMode,
        paginator: IPaginator?,
        pager: PagerState,
        spreads: ReadingSpreads,
        twoPages: Boolean,
        scroll: (Locator, Int?, Boolean) -> Unit,
    ) {
        val visible = chapter.intValue
        val state = controls
        val clip = state.readerClip(session.bandSessionId, session.currentSpineItemIndex)
        val vertical by rememberUpdatedState(mode == RenderMode.VERTICAL_SCROLL)
        val scrollTo by rememberUpdatedState(scroll)
        LaunchedEffect(session, visible) {
            follow.readerMoved(visible) {
                if (clip != null) {
                    Timber.tag("MediaOverlayDiag").d("Reader navigated to $visible; seeking narration")
                    session.start(visible, locator.value.narrationOffset(visible), resumeSavedNarration = false)
                }
            }
        }
        LaunchedEffect(session, clip) {
            // A synchronous seek may have replaced this run in the same composition.
            if (clip != null && clip.run != session.bandSessionId) return@LaunchedEffect
            follow.clip(
                resolve = { clip?.let { session.project(it.spine, it.index) } },
                show = { target ->
                    Timber.tag("MediaOverlayDiag").d("Narration moved to chapter $target; following")
                    if (vertical) scrollTo(Locator(target, 0, 0), null, false)
                    else chapter.intValue = target
                },
            )
        }
        LaunchedEffect(session, state.spineItemIndex, state.clipIndex, state.isPlaying) {
            Timber.tag("MediaOverlayDiag").d(
                "state spine=${state.spineItemIndex} clip=${state.clipIndex} " +
                    "playing=${state.isPlaying} chapter=$visible"
            )
        }
        val line = projection?.takeIf { it.chapterIndex == visible }?.fragment ?: return
        val cfi = line.blockCfi ?: return
        LaunchedEffect(session, visible, cfi, line.startAbs, mode, paginator, twoPages, pager) {
            if (mode == RenderMode.VERTICAL_SCROLL) {
                val point = converter.getLocatorFromCfi(book, visible, cfi, bookId) ?: return@LaunchedEffect
                val target = point.copy(charOffset = line.startAbs)
                val layout = paginator as? BookPaginator
                val fallback = layout?.findStablePageForLocator(target) ?: layout?.findStableSpineStartPage(visible)
                currentCoroutineContext().ensureActive()
                scrollTo(target, fallback, true)
            } else if (mode == RenderMode.PAGINATED) {
                val page = paginator?.findPageForCfiAndOffset(visible, cfi, line.startAbs) ?: return@LaunchedEffect
                val count = (paginator as? BookPaginator)?.totalPageCount ?: 0
                if (page !in spreads.visibleBookPages(pager.currentPage, count, twoPages)) {
                    pager.scrollToPage(spreads.bookPageToSpread(page, count, twoPages))
                }
            }
        }
    }
}
