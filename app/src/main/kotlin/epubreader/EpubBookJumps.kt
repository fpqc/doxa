package io.github.fpqc.doxa.epubreader

import androidx.compose.material3.DrawerState
import androidx.compose.runtime.snapshotFlow
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.LocatorConverter
import io.github.fpqc.doxa.shared.ReaderLocator as SharedReaderLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/** A single cancellable move spans drawer dismissal, resolving the source and landing.
 * Keep the viewport live while pagination grows. Thumbnails are read only on a jump. */
internal class EpubBookJumps(
    private val scope: CoroutineScope,
    private val epubBook: EpubBook,
    private val locatorConverter: LocatorConverter,
    val navigation: EpubReaderNavigationState,
    private val drawerState: DrawerState,
    val viewport: EpubViewport,
    private val jumpTrail: EpubJumpTrail,
    val visit: EpubOverviewVisit,
    private val browseAway: () -> Unit,
    private val clearPendingTtsRelocationState: (String) -> Unit,
) {
    private val chapters get() = epubBook.chapters

    fun followFootnote(href: String) {
        navigation.moves.launch(scope) {
            val book = viewport.paginator as? BookPaginator ?: return@launch
            val mode = viewport.currentRenderMode
            val origin = viewport.currentEpubJumpLocator()
            val currentChapterPath = chapters.getOrNull(viewport.currentChapterIndex)?.absPath.orEmpty()
            val extractionBaseUrl = "file://${epubBook.extractionBasePath.trimEnd('/')}/"
            // Preserve escapes through navigation. Decode only the comparison key.
            val bookRelativeHref = href.removePrefix(extractionBaseUrl).trimStart('/')
            val hrefPath = io.github.fpqc.doxa.epub.EpubFragmentLookup.resolveHref("", bookRelativeHref).first
            val hasBookRootPath = chapters.any { chapter ->
                chapter.absPath.trimStart('/') == hrefPath
            }
            val hrefForNavigation = if (hasBookRootPath) bookRelativeHref else href
            val resolutionBase = if (hasBookRootPath) "" else currentChapterPath
            val (targetLocator, targetPage) = resolve {
                withContext(Dispatchers.IO) {
                    val locator = book.findStableLocatorForHref(resolutionBase, hrefForNavigation)
                    locator to (locator?.let { book.findStablePageForLocator(it) }
                        ?: book.findStablePageForHref(resolutionBase, hrefForNavigation))
                }
            }
            if (viewport.paginator !== book || viewport.currentRenderMode != mode) return@launch
            if (targetLocator == null && targetPage == null) return@launch

            val destination = targetLocator ?: targetPage?.let { book.getLocatorForPage(it) }
            if (mode == RenderMode.PAGINATED && targetPage == null) return@launch
            destination?.let { recordEpubJump(it.toEpubJumpLocator(targetPage), origin) }
            viewport.land(this, mode, destination?.chapterIndex, targetPage, destination)
        }
    }

    fun overviewJump(page: Int) {
        navigation.moves.cancel()
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            viewport.jumpInOverview(page)
        }
    }

    fun navigateToToc(index: Int) {
        navigation.moves.launch(scope) {
            resolve { drawerState.close() }
            if (jumpToTocRow(index)) viewport.showBars = viewport.currentRenderMode == RenderMode.PAGINATED
        }
    }

    fun toSectionStart(row: Int?) {
        if (viewport.currentRenderMode != RenderMode.VERTICAL_SCROLL) return
        navigation.moves.launch(scope) {
            if (row != null && row >= 0 && jumpToTocRow(row)) return@launch
            val chapter = viewport.verticalChapter()
            val book = viewport.paginator as? BookPaginator
            val page = resolve { book?.findStableSpineStartPage(chapter) }
            if (viewport.currentRenderMode == RenderMode.VERTICAL_SCROLL && book === viewport.paginator) {
                viewport.scrollToVerticalStart(chapter, page)
            }
        }
    }

    fun chapterStartJumpLocator(chapterIndex: Int): SharedReaderLocator {
        return SharedReaderLocator(
            chapterIndex = chapterIndex,
            href = chapters.getOrNull(chapterIndex)?.absPath,
            cfi = "android-chapter"
        )
    }

    private fun fragmentJumpLocator(chapterIndex: Int, fragment: String?, href: String? = null): SharedReaderLocator {
        return SharedReaderLocator(
            chapterIndex = chapterIndex,
            href = href ?: chapters.getOrNull(chapterIndex)?.absPath,
            cfi = fragment?.let { "android-fragment:$it" } ?: "android-chapter"
        )
    }

    fun recordEpubJump(
        target: SharedReaderLocator?,
        currentLocator: SharedReaderLocator? = viewport.currentEpubJumpLocator()
    ) {
        if (target != null && target != currentLocator) browseAway()
        jumpTrail.record(currentLocator, target, chapters.size, visit.historyVisit, visit::jumpPreview)
    }

    fun navigateToDrawerItem(index: Int, image: EpubReaderImageReference? = null) {
        navigation.moves.launch(scope) {
            resolve { drawerState.close() }
            val mode = viewport.currentRenderMode
            val paged = mode == RenderMode.PAGINATED
            val book = viewport.paginator as? BookPaginator
            if (image == null && paged && book?.findChapterIndexForPage(viewport.currentSpreadFirstBookPage()) == index) return@launch
            if (image != null && !paged) {
                recordEpubJump(chapterStartJumpLocator(index))
                clearPendingTtsRelocationState("sidebar_image_vertical")
            }
            if (paged && book != null) beginToc()
            val target = resolve {
                if (image == null) book?.drawerChapter(index, mode) else book?.drawerImage(image, mode)
            }
            if (mode != viewport.currentRenderMode || (book != null && book !== viewport.paginator)) return@launch
            if (image != null && !paged) {
                viewport.land(this, mode, index, target?.page, target?.locator)
            } else if (target != null) {
                val origin = visit.visiblePageReturn
                when {
                    image == null && paged && origin != null -> visit.setSliderJumpOrigin(origin)
                    target.chapterStart -> recordEpubJump(chapterStartJumpLocator(index).copy(pageIndex = target.page))
                    else -> viewport.paginatedJumpLocatorForPage(target.page, target.locator, allowPageFallback = true)
                        ?.let { recordEpubJump(it) }
                }
                viewport.land(this, mode, index, target.page, target.locator, target.chapterStart)
            }
            if (image != null || target != null) viewport.showBars = paged && image == null
        }
    }

    fun navigateToEpubJumpLocator(locator: SharedReaderLocator, keepOverview: Boolean = false) =
        navigation.moves.launch(scope) {
            val source = viewport.paginator
            val jump = EpubHistoryJump(locator, chapters.lastIndex, source as? BookPaginator) { chapter, cfi ->
                locatorConverter.getLocatorFromCfi(epubBook, chapter, cfi)
            }
            val chapterIndex = jump.chapter
            when (val mode = viewport.currentRenderMode) {
                RenderMode.VERTICAL_SCROLL -> {
                    clearPendingTtsRelocationState("epub_jump_history")
                    val landing = resolve { jump.nativeVertical(viewport.nativeVerticalTotalPages) }
                    if (source !== viewport.paginator || mode != viewport.currentRenderMode) return@launch
                    viewport.land(this, mode, chapterIndex, landing.page, landing.locator)
                }

                RenderMode.PAGINATED -> {
                    val pageCount = viewport.totalBookPageCount()
                    navigation.navigatingToPosition {
                        val landing = resolve { jump.paginated(pageCount) }
                        if (source !== viewport.paginator || mode != viewport.currentRenderMode) return@launch
                        if (landing != null) viewport.land(this, mode, chapterIndex, landing.page, landing.locator, landing.chapterStart)
                    }
                }
            }
            if (!keepOverview && viewport.showBars) viewport.showBars = false
        }

    fun followJumpMarker(marker: SharedReaderLocator) {
        val target = jumpTrail.follow(
            marker, viewport.currentEpubJumpLocator(), chapters.size, visit.historyVisit, visit::jumpPreview
        ) ?: return
        navigateToEpubJumpLocator(target)
    }

    /** Paginator, waiting briefly for the paginated renderer to finish building one. */
    private suspend fun awaitBookPaginator(): BookPaginator? {
        (viewport.paginator as? BookPaginator)?.let { return it }
        return withTimeoutOrNull(5_000) {
            snapshotFlow { viewport.paginator }.filterIsInstance<BookPaginator>().first()
        }
    }

    fun navigateToSaved(jump: EpubSavedJump) {
        navigation.moves.launch(scope) {
            resolve { drawerState.close() }
            val mode = viewport.currentRenderMode
            recordEpubJump(jump.history)
            val paged = mode == RenderMode.PAGINATED
            navigation.navigatingToPosition(paged) {
                val book = viewport.paginator as? BookPaginator
                val target = resolve {
                    jump.resolve(mode, book) { chapter, cfi ->
                        locatorConverter.getLocatorFromCfi(epubBook, chapter, cfi)
                    }
                }
                if (mode != viewport.currentRenderMode || (book != null && book !== viewport.paginator)) return@launch
                if (target != null) viewport.land(this, mode, jump.chapter, target.page, target.locator, target.chapterStart)
                if (paged && viewport.showBars) viewport.showBars = false
            }
        }
    }

    private suspend fun EpubViewportMoves.Request.jumpToTocRow(tocIndex: Int): Boolean {
        val jump = epubBook.tocJump(tocIndex) ?: return false
        val chapterIndex = jump.chapter
        val fragmentId = jump.row.fragmentId
        val targetPath = jump.row.absolutePath
        val origin = viewport.currentEpubJumpLocator()
        val returnPage = visit.visiblePageReturn
        val book = resolve { awaitBookPaginator() } ?: return false
        val anchor = resolve { jump.anchor(book) }
        if (book !== viewport.paginator) return false
        val mode = viewport.currentRenderMode
        val paged = mode == RenderMode.PAGINATED
        if (paged) beginToc()
        val landing = resolve { jump.landing(book, mode, anchor) }
        if (book !== viewport.paginator || mode != viewport.currentRenderMode) return false
        if (landing == null) {
            Timber.tag("TOC_NAV_DEBUG").w("No reachable page for TOC row '%s'", jump.row.label)
            return false
        }
        val targetPage = landing.page
        fun recordTarget() = recordEpubJump(
            anchor.exact?.toEpubJumpLocator(targetPage)
                ?: fragmentJumpLocator(chapterIndex, fragmentId, targetPath).copy(pageIndex = targetPage),
            currentLocator = origin
        )
        if (paged) {
            val scrolled = viewport.land(this, mode, chapterIndex, targetPage, landing.locator, chapterStart = fragmentId == null)
            if (!scrolled || viewport.paginator !== book) return false
            viewport.sectionJump = anchor.marker?.let { viewport.spreadToBookPage(viewport.bookPageToSpread(targetPage)) to it }
            if (returnPage != null) visit.setSliderJumpOrigin(returnPage) else recordTarget()
            Timber.tag("LINK_NAV")
                .d("[CHAPTER-NAV] source=TOC_ENTRY_PAGINATED, to=$chapterIndex, page=$targetPage, anchor='$fragmentId', path='$targetPath'")
        } else {
            recordTarget()
            viewport.land(this, mode, chapterIndex, targetPage, landing.locator)
            // A short document may not scroll at all. Keep the chosen marker until browsing.
            viewport.sectionJump = anchor.marker?.let { targetPage to it }
        }
        return true
    }
}
