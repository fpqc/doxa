package io.github.fpqc.doxa.epubreader

import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.PlaybackHandoff
import io.github.fpqc.doxa.PlaybackHost
import io.github.fpqc.doxa.ReaderAutoScrollSession
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.requestReaderSpeech
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.LocatorConverter
import io.github.fpqc.doxa.tts.ReaderSpeechRequests
import io.github.fpqc.doxa.tts.TtsController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Resolve the selected source before a permission prompt or a queued launch can move the viewport.
 * Whole-chunk Sync always needs an explicit chapter from the playing chunk. */
internal inline fun selectedSpeechPassage(
    cfi: String, offset: Int, chapter: Int?, whole: Boolean, visibleChapter: () -> Int?,
): SpeechPosition.Passage? {
    val source = chapter ?: if (whole) return null else visibleChapter() ?: return null
    return SpeechPosition.Passage(source, cfi, offset, whole)
}

/** Starts from a viewport. The book session owns the request across layout and projection work,
 * while the service takes ownership only when submit succeeds. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class EpubSpeechStarts(
    private val surface: EpubSpeechSurface,
    private val scope: CoroutineScope,
    private val scroll: ReaderAutoScrollSession,
    private val requestPermission: (() -> Unit) -> Unit,
    private val locatorConverter: LocatorConverter,
    private val epubBook: EpubBook,
    private val coverImagePath: String?,
    private val replacements: EpubReplacementRules,
    private val prefs: EpubReaderReadingPrefsState,
    private val ttsController: TtsController,
) {
    private val session = surface.speechSession
    private val follow = surface.speechFollow
    private val viewport = surface.viewport

    fun toggle(applySync: (SyncEvent) -> Unit) {
        if (surface.sessionActive || session.sync.state.phase is SyncPhase.Starting) {
            applySync(SyncEvent.Stop)
            ttsController.stop()
            return
        }
        requestPermission {
            scroll.stop()
            follow.start()
            surface.enterSyncedReading()
            val request = requestReaderSpeech()
            session.begin(request, if (follow.syncState.value) surface.position() else null)
            scope.launch { page(request) }
        }
    }

    fun selection(cfi: String, offset: Int, chapter: Int?) = select(cfi, offset, chapter, whole = false)

    fun chunk(cfi: String, offset: Int, chapter: Int) = select(cfi, offset, chapter, whole = true)

    private fun select(cfi: String, offset: Int, chapter: Int?, whole: Boolean) {
        val passage = selectedSpeechPassage(cfi, offset, chapter, whole) {
            if (viewport.currentRenderMode == RenderMode.VERTICAL_SCROLL) viewport.currentChapterIndex
            else (viewport.paginator as? BookPaginator)?.findChapterIndexForPage(viewport.currentSpreadFirstBookPage())
        }
        requestPassage(passage, retarget = false)
    }

    fun retarget(passage: SpeechPosition.Passage) = requestPassage(passage, retarget = true)

    private fun requestPassage(passage: SpeechPosition.Passage?, retarget: Boolean) {
        if (passage != null) requestPermission {
            // A queued Sync command cannot reclaim playback from another player.
            if (retarget && !PlaybackHandoff.canPublish(PlaybackHost.SPEECH)) return@requestPermission
            follow.start()
            val request = if (retarget) ReaderSpeechRequests.next() else requestReaderSpeech()
            surface.enterSyncedReading()
            submitPassage(request, passage)
        }
        scroll.stop()
    }

    private fun submitPassage(request: Long, passage: SpeechPosition.Passage) {
        session.begin(request, passage.takeIf { follow.syncState.value })
        scope.launch {
            session.sync.prepareStart(request) {
                val bookPaginator = viewport.paginator as? BookPaginator ?: return@prepareStart false
                session.submit(
                    request, bookPaginator, passage.chapter, null, passage.cfi, passage.offset,
                    passage.wholeChunk, replacements.speech, prefs.currentTtsMode, epubBook,
                    coverImagePath, ttsController,
                )
            }
        }
    }

    suspend fun page(
        request: Long, destinationPage: Int? = null,
        startPaused: Boolean = false, wholeVisibleChunk: Boolean = false,
    ) = session.sync.prepareStart(request) {
        if (!ReaderSpeechRequests.valid(request)) return@prepareStart false
        val bookPaginator = awaitSpeechLayout(request) { viewport.paginator as? BookPaginator }
            ?: return@prepareStart false
        val isNativeVerticalMode = viewport.currentRenderMode == RenderMode.VERTICAL_SCROLL
        val isTwoPageSpread = viewport.isTwoPageSpread
        val nativeStartLocator = if (isNativeVerticalMode) viewport.currentNativeVerticalLocator() else null
        val currentPage = if (follow.syncState.value && viewport.currentRenderMode == RenderMode.PAGINATED) {
            val page = destinationPage ?: viewport.currentSpreadFirstBookPage()
            val active = { ReaderSpeechRequests.valid(request) && viewport.paginator === bookPaginator }
            speechLanding(viewport.bookPageToSpread(page), viewport.spreads().spreadCount(bookPaginator.totalPageCount, isTwoPageSpread),
                destinationPage == null, active, { bookPaginator.firstSpeechOnSpread(it, isTwoPageSpread) },
                viewport.paginatedJump::toSpread) ?: run {
                if (active()) session.sync.waitForText(request, page)
                return@prepareStart false
            }
        } else destinationPage ?: nativeStartLocator
            ?.let { locator -> bookPaginator.findStablePageForLocator(locator) }
            ?: if (isNativeVerticalMode) {
                viewport.nativeVerticalCurrentPage
            } else {
                viewport.currentSpreadFirstBookPage()
            }
        val chapterIndex = nativeStartLocator?.chapterIndex
            ?: bookPaginator.findChapterIndexForPage(currentPage)
            ?: return@prepareStart false
        val cfi = nativeStartLocator?.let { locatorConverter.getCfiFromLocator(epubBook, it, session.bookId) }
        session.submit(
            request, bookPaginator, chapterIndex, currentPage, cfi, nativeStartLocator?.charOffset ?: 0,
            wholeVisibleChunk, replacements.speech, prefs.currentTtsMode, epubBook, coverImagePath,
            ttsController, paused = startPaused,
        )
    }
}
