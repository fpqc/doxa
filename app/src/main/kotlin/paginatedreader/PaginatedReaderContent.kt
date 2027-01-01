// PaginatedReader.kt
@file:Suppress("VariableNeverRead")

package io.github.fpqc.doxa.paginatedreader

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.widget.Toast
import io.github.fpqc.doxa.epubreader.ReaderExperiments
import io.github.fpqc.doxa.epubreader.PaginatedJump
import io.github.fpqc.doxa.copyPlainTextToClipboard
import androidx.compose.ui.unit.isSpecified
import androidx.annotation.RequiresApi
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import io.github.fpqc.doxa.shared.LocalEInkImageColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import androidx.core.net.toUri
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.request.ImageRequest.Builder
import coil3.request.crossfade
import io.github.fpqc.doxa.BuildConfig
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.epubreader.UserHighlight
import io.github.fpqc.doxa.shared.HighlightStyle
import io.github.fpqc.doxa.shared.ReaderLocator as SharedReaderLocator
import io.github.fpqc.doxa.shared.ui.sharedNativeCssBox
import io.github.fpqc.doxa.shared.ui.sharedPaginatedPagerRightToLeft
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.File
import kotlin.math.roundToInt
import io.github.fpqc.doxa.shared.reader.SharedPlaybackFragment
import io.github.fpqc.doxa.shared.reader.matchesBlock
import io.github.fpqc.doxa.shared.reader.withPlaybackFragmentBackground


/**
 * The filter a content image is drawn with.
 *
 * An e-ink panel dithers any colour it is handed. Greying the bitmap at the image, rather
 * than the whole page, keeps the already-painted chrome at its exact palette levels; and
 * desaturation wins over a book's `invert(100%)`, because inverting first would only draw
 * the negative of a picture on a page meant to read as print.
 */
internal fun imageColorFilterFor(invert: Boolean, eInkFilter: ColorFilter?): ColorFilter? = when {
    eInkFilter != null -> eInkFilter
    invert -> ColorFilter.colorMatrix(ColorMatrix(nativeInvertColorMatrix()))
    else -> null
}

// The cache lookup is bound to one paginator. A reflow can replace it with a
// different paginator at the same generation, even at the same page index.
// Within a paginator, generation changes refresh the existing slot in place.
@Composable
internal fun rememberPaginatedPage(
    bookPageIndex: Int,
    generation: Int,
    spreads: ReadingSpreads,
    onGetCachedPage: (Int) -> Page?,
    prefetchAdjacent: Boolean,
    onGetPage: (Int, Boolean) -> Page?
): Page? {
    // A cache hit lets lazy precomposition measure real text. Keep the normal
    // request after composition for misses, revalidation and chapter prefetch.
    // A one-page prefix correction can move the left page's numeric key
    // into the right slot. Its old content belongs to a different origin.
    val origin = spreads.origin
    var pageContent by remember(onGetCachedPage, bookPageIndex, origin) {
        mutableStateOf(onGetCachedPage(bookPageIndex))
    }
    // Reissue on release even when the last preview is already in the correct slot.
    LaunchedEffect(onGetCachedPage, bookPageIndex, generation, origin, prefetchAdjacent) {
        if (origin != spreads.origin) return@LaunchedEffect
        if (DEBUG_PAGE_TURN_DIAG) {
            Timber.tag("PageTurnDiag").d("Page $bookPageIndex: Starting content fetch")
        }
        val fetchStartTime = if (DEBUG_PAGE_TURN_DIAG) System.currentTimeMillis() else 0L

        val fetchBlinkStart = System.currentTimeMillis()
        val freshPage = onGetPage(bookPageIndex, prefetchAdjacent)
        Timber.tag(EpubSpreadBlinkTag).d(
            "page_fetch book=$bookPageIndex gen=$generation " +
                "null=${freshPage == null} blocks=${freshPage?.content?.size ?: -1} " +
                "ms=${System.currentTimeMillis() - fetchBlinkStart}"
        )
        pageContent = freshPage

        if (DEBUG_PAGE_TURN_DIAG) {
            val fetchDuration = System.currentTimeMillis() - fetchStartTime
            Timber.tag("PageTurnDiag").d("Page $bookPageIndex: Content fetched in ${fetchDuration}ms")
        }
    }
    return pageContent
}

@Suppress("unused")
@SuppressLint("UnusedBoxWithConstraintsScope", "BinaryOperationInTimber")
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@Composable
internal fun PaginatedReaderContent(
    spreads: ReadingSpreads,
    uiState: PaginatedReaderUiState,
    pagerState: PagerState,
    isPageTurnAnimationEnabled: Boolean,
    paginatedJump: PaginatedJump,
    residentTurnAnimation: Boolean = isPageTurnAnimationEnabled,
    captureOverviewPage: @Composable (Int) -> Modifier = { Modifier },
    readout: SpreadReadout = SpreadReadout(),
    bookmarkCorner: @Composable (Int) -> Unit = {},
    onOverviewPageSelected: ((Int) -> Unit)? = null,
    overviewAnimationMillis: Int = 220,
    isRightToLeftPagination: Boolean = false,
    isTwoPageSpread: Boolean = false,
    totalBookPageCount: Int = uiState.totalPageCount,
    spreadGutterDp: Float = EpubPageSpread.SpreadGutterDp.toFloat(),
    effectiveBg: Color,
    effectiveText: Color,
    selectedMark: EpubSearchMark?,
    playbackFragment: SharedPlaybackFragment?,
    wordAtPlayback: ((SharedPlaybackFragment) -> SharedPlaybackFragment)?,
    speechChapter: Int?,
    textStyle: TextStyle,
    imageSizeMultiplier: Float,
    hideImages: Boolean = false,
    horizontalPadding: Dp,
    verticalPadding: Dp,
    onGetCachedPage: (Int) -> Page?,
    onGetPage: (Int, Boolean) -> Page?,
    onGetChapterIndex: (Int) -> Int?,
    onGetChapterPath: (Int) -> String?,
    onLinkClick: (currentChapterPath: String, href: String, onNavComplete: (Int) -> Unit) -> Unit,
    onInternalLinkNavigated: (Int, Locator?) -> Unit,
    onTap: (Offset?) -> Unit,
    onWordSelectedForAiDefinition: (String) -> Unit,
    onTranslate: (String) -> Unit,
    onSearch: (String) -> Unit,
    onSyncToChunk: ((String, Int, Int) -> Unit)? = null,
    onStartTtsFromSelection: (String, Int) -> Unit,
    onNoteRequested: (UserHighlight?) -> Unit,
    onGetChapterInfo: (Int) -> Pair<String, Int?>?,
    /**
     * The whole chapter's text blocks, for placing highlights that carry no absolute offsets.
     *
     * Every highlight created in a WebView surface stores only its selected text. Resolving that
     * against a single page's blocks is what duplicated repeated sentences and lost multi-paragraph
     * selections, so this returns the chapter, and it suspends because the chapter may still need
     * parsing.
     */
    /**
     * The reader-wide chapter indexes highlights are placed against.
     *
     * Owned above this surface so every surface shares one answer: a highlight created in a WebView
     * stores only its text, and each surface resolving that text separately meant each could anchor it
     * differently, and switching modes redid the work.
     */
    chapterHighlightIndexes: ChapterHighlightIndexes,
    userHighlights: List<UserHighlight>,
    onHighlightCreated: (String, String, String, SharedReaderLocator, HighlightStyle) -> Unit,
    /**
     * Recolour/restyle a highlight that already exists, by id.
     *
     * A selection made inside an existing highlight is the same highlight, and the WebView surface
     * has always treated a colour tap there as an edit (`updateHighlightStyle`), not as a second
     * annotation stacked on the first. Adding one here instead made the tap look like it did nothing:
     * the new highlight covered the same words with the same colour, so nothing visibly changed while
     * the annotation list grew.
     */
    onHighlightRecolored: (highlightId: String, colorArgb: Int, style: HighlightStyle) -> Unit,
    onHighlightDeleted: (String) -> Unit,
    activeHighlightPalette: List<Int>,
    onOpenPaletteManager: () -> Unit,
    isDarkTheme: Boolean,
    pageTextureModifier: Modifier = Modifier,
    pageTextureBitmap: ImageBitmap? = null,
    pageTextureAlpha: Float = 0f
) {
    val taps = rememberEbookTaps(onTap)
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val pageViewConfiguration = LocalViewConfiguration.current
    var showExternalLinkDialog by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val imageLoader = context.imageLoader
    val textMeasurer = rememberTextMeasurer()
    val selectionState = remember { PageSelection() }
    val rsvp = io.github.fpqc.doxa.epubreader.LocalRsvpPages.current
    val handleWordPress: (PaginatedSelection?) -> Unit = { selection ->
        val chapter = selection?.let { onGetChapterIndex(it.startPageIndex) }
        if (rsvp != null && selection != null && chapter != null) {
            selectionState.active = null
            rsvp.select(selection, chapter)
        } else if (onSyncToChunk != null && selection != null && chapter != null) {
            selectionState.active = null
            onSyncToChunk(selection.startBaseCfi, selection.startBlockCharOffset + selection.startOffset, chapter)
        } else selectionState.active = selection
    }

    if (showExternalLinkDialog != null) {
        val urlToShow = showExternalLinkDialog!!
        AlertDialog(
            onDismissRequest = { showExternalLinkDialog = null },
            title = { Text(stringResource(R.string.dialog_external_link_title)) },
            text = {
                Text(
                    stringResource(R.string.dialog_external_link_desc, urlToShow)
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.End) {
                    TextButton(
                        onClick = {
                            val copied = copyPlainTextToClipboard(
                                context = context,
                                label = context.getString(R.string.clip_label_copied_link),
                                text = urlToShow
                            )
                            if (!copied) {
                                Toast.makeText(context, context.getString(R.string.error_copy_to_clipboard), Toast.LENGTH_SHORT).show()
                            }
                            showExternalLinkDialog = null
                        }) { Text(stringResource(R.string.action_copy)) }
                    TextButton(
                        onClick = {
                            val intent = Intent(Intent.ACTION_VIEW, urlToShow.toUri())
                            try {
                                context.startActivity(intent)
                            } catch (e: ActivityNotFoundException) {
                                Timber.e(
                                    e, "No activity found to handle intent for URL: $urlToShow"
                                )
                                Toast.makeText(
                                    context, context.getString(R.string.error_no_browser), Toast.LENGTH_LONG
                                ).show()
                            }
                            showExternalLinkDialog = null
                        }) { Text(stringResource(R.string.action_open)) }
                }
            },
            dismissButton = {
                TextButton(onClick = { showExternalLinkDialog = null }) { Text(stringResource(R.string.action_cancel)) }
            })
    }

    var pageTurnTouchY by remember { mutableStateOf<Float?>(null) }

    val blockLayoutMap = selectionState.layouts

    var pagerWindowBounds by remember { mutableStateOf(Rect.Zero) }
    val handleDrags = selectionState.drags
    val crossPage = remember(pagerState, uiState.generation, isTwoPageSpread) { CrossPageSelection() }

    // Keep the current page count and spread mode in the long-running turn tracker.
    val latestTotalBookPages = rememberUpdatedState(totalBookPageCount)
    val latestTwoPageSpread = rememberUpdatedState(isTwoPageSpread)
    val spreadTap = remember { SpreadTapPosition() }
    LaunchedEffect(pagerState, spreads, crossPage) {
        var previousSpread = pagerState.currentPage
        snapshotFlow { pagerState.currentPage }.collect { newSpread ->
            // Keep attached neighbours for dragging and selection. Drop layouts
            // left behind by earlier turns before retaining another spread.
            blockLayoutMap.pruneDetached()
            val turnTotalBook = latestTotalBookPages.value
            val turnTwoPage = latestTwoPageSpread.value
            val outgoing = spreads.visibleBookPages(previousSpread, turnTotalBook, turnTwoPage)
            Timber.tag(EpubSpreadBlinkTag).d(
                "spread_turn fromSpread=$previousSpread toSpread=$newSpread " +
                    "fromBooks=$outgoing " +
                    "toBooks=${spreads.visibleBookPages(newSpread, turnTotalBook, turnTwoPage)} " +
                    "totalBook=$turnTotalBook twoPage=$turnTwoPage"
            )
            crossPage.onTurn(previousSpread, newSpread, outgoing.lastOrNull() ?: previousSpread)
            previousSpread = newSpread
        }
    }

    @Composable
    fun SpreadBookPage(
        bookPageIndex: Int,
        previewModifier: Modifier,
        containerModifier: Modifier,
        readingBookmarkSpread: Int?
    ) {
        val pageContent = rememberPaginatedPage(
            bookPageIndex, uiState.generation, spreads, onGetCachedPage,
            prefetchAdjacent = onOverviewPageSelected == null || !paginatedJump.followingPreview(),
            onGetPage = onGetPage
        )
        val pageChapterIndex = onGetChapterIndex(bookPageIndex)
        val currentChapterPath = remember(onGetCachedPage, pageChapterIndex) {
            onGetChapterPath(bookPageIndex)
        }
        var pageLayoutCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
        val searchMark = selectedMark?.inChapter(pageChapterIndex)
        // Page char range derived from the fetched blocks. Unknown until content
        // arrives; the scope filter then falls back to chapter-only behavior.
        val pageTextBlocks = remember(pageContent) {
            pageContent?.content?.extractTextBlocks().orEmpty()
        }
        val pageSpeech = if (rsvp != null) rsvp.highlight(pageChapterIndex, pageTextBlocks)
            else playbackFragment?.takeIf { speechMatchesChapter(speechChapter, pageChapterIndex) }
        val followsWords = rsvp == null && pageSpeech != null && wordAtPlayback != null &&
            pageTextBlocks.any { block ->
                pageSpeech.matchesBlock(block.cfi) && block.startCharOffsetInSource < pageSpeech.endAbs &&
                    block.startCharOffsetInSource + block.content.length > pageSpeech.startAbs
            }
        // Only link-bearing pages need a window-to-block hit test on finger down.
        val hasPageLinks = remember(pageTextBlocks) {
            pageTextBlocks.any { it.content.hasReaderLinks() }
        }
        // Placed highlights are cached against their exact inputs. Resolving one can mean searching a
        // whole chapter for the highlight's text, and this is called for every composed page on every
        // recomposition, so doing it unconditionally made page turns redo the same searches dozens of
        // times for answers that had not changed. The chapter index is a key rather than read inside,
        // so landing one for a chapter recomputes exactly the pages that needed it.
        val pageChapterIndexValue = chapterHighlightIndexes.forChapter(pageChapterIndex)
        val pageUserHighlights = remember(
            pageChapterIndex,
            pageTextBlocks,
            userHighlights,
            pageChapterIndexValue
        ) {
            resolvePaginatedPageHighlights(
                scope = PaginatedPageScope(
                    chapterIndex = pageChapterIndex,
                    textBlocks = pageTextBlocks
                ),
                highlights = userHighlights,
                chapterTextIndex = pageChapterIndexValue
            )
        }
        val selectionStartsHere = selectionState.active?.startPageIndex == bookPageIndex
        LaunchedEffect(bookPageIndex, pageUserHighlights, selectionStartsHere) {
            if (selectionStartsHere) {
                selectionState.publish(bookPageIndex, pageUserHighlights)
            }
        }
        val themedPageContent = remember(pageContent, isDarkTheme, effectiveBg, effectiveText) {
            pageContent?.applyReaderThemeForDisplay(
                isDarkTheme = isDarkTheme,
                themeBackgroundColor = effectiveBg,
                themeTextColor = effectiveText
            )
        }
        // Blink diagnosis: fires only on placeholder<->content transitions
        // (and first composition), never on plain recompositions.
        if (BuildConfig.DEBUG) LaunchedEffect(bookPageIndex, themedPageContent != null) {
            Timber.tag(EpubSpreadBlinkTag).d(
                "page_shown book=$bookPageIndex hasContent=${themedPageContent != null} gen=${uiState.generation}"
            )
        }

        if (READER_LINK_DIAGNOSTICS_ENABLED) LaunchedEffect(bookPageIndex, pageChapterIndex, currentChapterPath, themedPageContent) {
            val page = themedPageContent ?: return@LaunchedEffect
            Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                "page_render page=$bookPageIndex chapter=$pageChapterIndex " +
                    "chapterPath=${currentChapterPath.orEmpty().readerLinkDiagPreview()} " +
                    page.readerPageLinkDiagSummary()
            )
        }

        val lastTextBlock = remember(pageTextBlocks) { pageTextBlocks.lastOrNull { it.cfi != null } }
        LaunchedEffect(crossPage, bookPageIndex, selectionState.active, lastTextBlock, handleDrags.dragging) {
            crossPage.observeEdge(bookPageIndex, selectionState.active, lastTextBlock, handleDrags.dragging)
        }

        val request = crossPage.requestFor(bookPageIndex)
        LaunchedEffect(request, pageContent) {
            if (request == null || pageContent == null) return@LaunchedEffect
            val firstTextBlock = pageTextBlocks.firstOrNull { it.cfi != null } ?: run {
                crossPage.consume(request, selectionState.active)
                return@LaunchedEffect
            }

            var layoutInfo: Triple<TextLayoutResult, LayoutCoordinates, TextContentBlock>? =
                null
            for (i in 0 until 20) {
                layoutInfo = blockLayoutMap["${firstTextBlock.cfi}_$bookPageIndex"]
                if (layoutInfo != null && layoutInfo.second.isAttached) break
                delay(50)
            }

            if (!crossPage.consume(request, selectionState.active) || layoutInfo == null || !layoutInfo.second.isAttached) {
                return@LaunchedEffect
            }
            val endIndex = crossPagePrefixEnd(firstTextBlock.content.text)
            if (endIndex == 0) return@LaunchedEffect

            try {
                val path = layoutInfo.first.getPathForRange(0, endIndex)
                val localRect = path.getBounds()
                val windowTopLeft =
                    layoutInfo.second.localToWindow(localRect.topLeft)
                val windowBottomRight =
                    layoutInfo.second.localToWindow(localRect.bottomRight)

                selectionState.active = request.extend(
                    firstTextBlock, endIndex, Rect(windowTopLeft, windowBottomRight)
                )
            } catch (e: Exception) {
                Timber.e(e, "CrossPageSelection: Failed to create selection")
            }
        }

        val onGeneralTapCallback: (Offset) -> Unit = { offset ->
            val tap = spreadTap.resolve(offset, latestTwoPageSpread.value)
            Timber.tag(TAG_PAGINATED_LINK_DIAG).d("page_general_tap page=$bookPageIndex position=$tap")
            selectionState.active = null
            taps.tap(tap)
        }
        val latestGeneralTap = rememberUpdatedState(onGeneralTapCallback)
        val onLinkClickCallback: (String) -> Unit = { href ->
            Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                "link_click_callback page=$bookPageIndex currentPagerPage=${pagerState.currentPage} " +
                    "chapterPath=${currentChapterPath.orEmpty().readerLinkDiagPreview()} " +
                    "href=${href.readerLinkDiagPreview()}"
            )
            if (href.isReaderExternalHref()) {
                Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                    "external_link_dialog href=${href.readerLinkDiagPreview()}"
                )
                showExternalLinkDialog = href.readerExternalHrefForDisplay()
            } else {
                val path = currentChapterPath
                if (path == null) {
                    Timber.tag(TAG_PAGINATED_LINK_DIAG).w(
                        "internal_link_dropped reason=missing_current_chapter_path href=${href.readerLinkDiagPreview()}"
                    )
                } else {
                    onLinkClick(path, href) { targetPageIndex ->
                        onInternalLinkNavigated(targetPageIndex, null)
                        coroutineScope.launch {
                            Timber.tag(READER_UI_STABLE_PAGE_NAV_TAG).d(
                                "link_scroll targetPage=$targetPageIndex currentPage=${pagerState.currentPage}"
                            )
                            spreads.retarget(onGetChapterIndex(targetPageIndex) ?: -1)
                            paginatedJump.toSpread(
                                spreads.bookPageToSpread(
                                    targetPageIndex,
                                    totalBookPageCount,
                                    isTwoPageSpread
                                )
                            )
                        }
                    }
                }
            }
        }
        val latestPageLayoutCoordinates = rememberUpdatedState(pageLayoutCoordinates)
        val latestOnLinkClickCallback = rememberUpdatedState(onLinkClickCallback)
        val pageHorizontalPaddingPx = with(density) { horizontalPadding.roundToPx() }
        val pageVerticalPaddingPx = with(density) { verticalPadding.roundToPx() }
        val pageContentBoundsProvider = {
            pageLayoutCoordinates
                ?.takeIf { it.isAttached }
                ?.androidEpubPageContentBounds(
                    horizontalPaddingPx = pageHorizontalPaddingPx,
                    verticalPaddingPx = pageVerticalPaddingPx
                )
        }
        val cutoffLogSignatures = remember(pageContent) {
            mutableStateMapOf<String, Boolean>()
        }
        val renderedBlockBounds = remember(pageContent) {
            mutableStateMapOf<Int, AndroidEpubRenderedBlockBounds>()
        }
        // Window bounds move on every fling frame. Only debug builds consume these logs.
        val cutoffDiagnosticsEnabled = BuildConfig.DEBUG && !uiState.isLoading
        // Only built while diagnostics are enabled: this ran on every
        // recomposition of every page slot otherwise, and was the sampled
        // allocation in a GC-pressure ANR.
        val cutoffDiagnosticsContext = if (cutoffDiagnosticsEnabled) {
            "generation=${uiState.generation} loading=${uiState.isLoading} pageCount=${uiState.totalPageCount} " +
                "density=${density.density} fontScale=${density.fontScale} " +
                "locale=${context.resources.configuration.locales[0]} " +
                "layoutDirection=${context.resources.configuration.layoutDirection}"
        } else ""

        Box(
            modifier = containerModifier
                // Keep the paper inside the curl so the flat pager slot cannot cover the next page.
                .then(previewModifier)
                .background(effectiveBg)
                .then(pageTextureModifier)
                .onGloballyPositioned { coordinates ->
                    pageLayoutCoordinates = coordinates
                    if (cutoffDiagnosticsEnabled) {
                        logAndroidEpubPageBoundsIfNeeded(
                            pageIndex = bookPageIndex,
                            pageContentBounds = coordinates.androidEpubPageContentBounds(
                                horizontalPaddingPx = pageHorizontalPaddingPx,
                                verticalPaddingPx = pageVerticalPaddingPx
                            ),
                            diagnosticsContext = cutoffDiagnosticsContext,
                            signatureAlreadyLogged = { signature ->
                                cutoffLogSignatures[signature] == true
                            },
                            markSignatureLogged = { signature ->
                                cutoffLogSignatures[signature] = true
                            }
                        )
                    }
                }
                .then(if (!hasPageLinks) Modifier else Modifier.pointerInput(bookPageIndex, pageViewConfiguration.touchSlop) {
                    awaitEachGesture {
                        awaitReaderLinkTap(
                            source = "PageLinkInterceptor:page=$bookPageIndex",
                            urlAtPosition = { offset ->
                                val hit = latestPageLayoutCoordinates.value
                                    ?.takeIf { it.isAttached }
                                    ?.let { coordinates ->
                                        blockLayoutMap.readerLinkAtPagePosition(
                                            pageCoordinates = coordinates,
                                            pageIndex = bookPageIndex,
                                            position = offset
                                        )
                                    }
                                if (hit != null) {
                                    Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                                        "page_link_interceptor_hit page=$bookPageIndex block=${hit.blockIndex} " +
                                            "cfi=${hit.cfi.orEmpty().readerLinkDiagPreview()} " +
                                            "href=${hit.href.readerLinkDiagPreview()}"
                                    )
                                }
                                hit?.href
                            },
                            touchSlop = pageViewConfiguration.touchSlop,
                            onLinkClick = { latestOnLinkClickCallback.value(it) }
                        )
                    }
                })
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                    detectTapGestures(onTap = { latestGeneralTap.value(it) })
                })
                Box(modifier = Modifier.fillMaxSize().padding(
                    horizontal = horizontalPadding,
                    vertical = verticalPadding
                // Paginated pages own their breaks: never let an oversize block
                // (forced whole-table placement, unclamped indents) paint into
                // neighboring pages or under system bars.
                ).clipToBounds(), contentAlignment = Alignment.TopStart) {
                    if (themedPageContent != null) {
                        val displayPage = themedPageContent

                            val searchHighlightColor =
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                            val ttsHighlightColor = if (rsvp != null) SharedPlaybackFragment.wordColor
                                else MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)

                        // Vertical-rl pages render with the native tategaki engine
                        // (VerticalPageContent): same layout code pagination measures
                        // with, columns stacking right-to-left. Everything else
                        // keeps the horizontal Compose rendering below.
                        val isVerticalPage = displayPage.content.isVerticalReaderPage()
                        // Keep the regular span renderer for previews, nested content, publisher
                        // backgrounds and interactions where the order of paint layers matters.
                        val drawSpeech = followsWords && !isVerticalPage && onOverviewPageSelected == null &&
                            searchMark == null && selectionState.active == null && pageUserHighlights.highlights.isEmpty() &&
                            displayPage.content.all { it is ParagraphBlock && it.canPaintSpeechBehindText() }
                        val ttsHighlightInfo = if (followsWords && !drawSpeech)
                            wordAtPlayback!!(pageSpeech!!) else pageSpeech
                        if (isVerticalPage) {
                            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                                VerticalPageContent(
                                    blocks = displayPage.content,
                                    textStyle = textStyle,
                                    pageHeightPx = constraints.maxHeight.coerceAtLeast(1),
                                    contentWidthPx = constraints.maxWidth.coerceAtLeast(1).toFloat(),
                                    imageSizeMultiplier = imageSizeMultiplier,
                                    hideImages = hideImages,
                                    searchMark = searchMark,
                                    searchHighlightColor = searchHighlightColor,
                                    ttsHighlightInfo = ttsHighlightInfo,
                                    ttsHighlightColor = ttsHighlightColor,
                                    pageUserHighlights = pageUserHighlights.highlights,
                                    highlightRangesByBlock = pageUserHighlights.rangesByBlock(),
                                    highlightById = pageUserHighlights.highlights.associateBy { it.id },
                                    fallbackTextColor = effectiveText,
                                    onLinkClick = onLinkClickCallback,
                                    onGeneralTap = onGeneralTapCallback,
                                    onHighlightClick = { highlight ->
                                        onNoteRequested(highlight)
                                        selectionState.active = null
                                    }
                                )
                            }
                        } else {
                        // Measure page blocks at their natural height; pagination, not Column, owns page breaks.
                        // The content must start at the page's top edge: wrapContentHeight's default
                        // alignment centres an overlong page inside the page box, which cuts the first
                        // line in half (visible as soon as a page opens with a block that has a top
                        // margin) instead of letting the page clip at the bottom where it belongs.
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                // A forced single image can be taller than the page once its
                                // opening margin is added. Pass the real viewport down for contain-fit.
                                .wrapContentHeight(Alignment.Top, unbounded = displayPage.content.singleOrNull() !is ImageBlock)
                        ) {
                            displayPage.content.forEach { block ->
                                val marginModifier = Modifier.padding(
                                    top = block.style.margin.top.coerceAtLeast(0.dp),
                                    bottom = block.style.margin.bottom.coerceAtLeast(
                                        0.dp
                                    )
                                )

                                val alignModifier =
                                    if (block.style.horizontalAlign == "center") {
                                        Modifier.align(Alignment.CenterHorizontally)
                                    } else {
                                        Modifier.padding(
                                            start = block.style.margin.left.coerceAtLeast(
                                                0.dp
                                            ),
                                            end = block.style.margin.right.coerceAtLeast(
                                                0.dp
                                            )
                                        )
                                    }

                                // Narrow the space offered to the block before it fills it. The other order
                                // pins the width to the page and silently drops `max-width`: an epigraph
                                // with `display: table; max-width: 80%; margin: auto` then rendered at full
                                // width even though the paginator had measured it narrower.
                                val widthModifier = Modifier
                                    .widthIn(
                                        min = block.style.minWidth.takeIf { it.isSpecified && it > 0.dp } ?: Dp.Unspecified,
                                        max = block.style.maxWidth.takeIf { it.isSpecified && it > 0.dp } ?: Dp.Unspecified
                                    )
                                    .then(
                                        if (block.style.width != Dp.Unspecified) {
                                            Modifier.width(block.style.width)
                                        } else {
                                            Modifier.fillMaxWidth()
                                        }
                                    )

                                val styleModifier =
                                    alignModifier.then(widthModifier)
                                        .drawCssBorders(
                                            blockStyle = block.style,
                                            density = density
                                        )
                                        .then(if (block.style.visibility == "hidden") Modifier.graphicsLayer(alpha = 0f) else Modifier)

                                val diagnosticModifier = if (!BuildConfig.DEBUG) Modifier else
                                    Modifier.onGloballyPositioned { coordinates ->
                                        val actualHeight =
                                            coordinates.size.height
                                        if (cutoffDiagnosticsEnabled) {
                                            val pageContentBounds = pageContentBoundsProvider()
                                            if (pageContentBounds != null) {
                                                renderedBlockBounds[block.blockIndex] = AndroidEpubRenderedBlockBounds(
                                                    blockIndex = block.blockIndex,
                                                    kind = block.androidEpubKindName(),
                                                    leftPx = coordinates.positionInWindow().x.roundToInt(),
                                                    topPx = coordinates.positionInWindow().y.roundToInt() - pageContentBounds.topPx,
                                                    widthPx = coordinates.size.width,
                                                    heightPx = coordinates.size.height,
                                                    expectedHeightPx = block.expectedHeight,
                                                    sourceRange = block.androidEpubSourceRangeLabel(),
                                                    textChars = block.androidEpubTextCharCount(),
                                                    marginTopPx = with(density) { block.style.margin.top.coerceAtLeast(0.dp).roundToPx() },
                                                    marginBottomPx = with(density) { block.style.margin.bottom.coerceAtLeast(0.dp).roundToPx() },
                                                    paddingTopPx = with(density) { block.style.padding.top.coerceAtLeast(0.dp).roundToPx() },
                                                    paddingBottomPx = with(density) { block.style.padding.bottom.coerceAtLeast(0.dp).roundToPx() }
                                                )
                                            }
                                            val didLogOverflow = logAndroidEpubBlockOverflowIfNeeded(
                                                pageIndex = bookPageIndex,
                                                block = block,
                                                coordinates = coordinates,
                                                pageContentBounds = pageContentBounds,
                                                diagnosticsContext = cutoffDiagnosticsContext,
                                                signatureAlreadyLogged = { signature ->
                                                    cutoffLogSignatures[signature] == true
                                                },
                                                markSignatureLogged = { signature ->
                                                    cutoffLogSignatures[signature] = true
                                                }
                                            )
                                            if (didLogOverflow) {
                                                logAndroidEpubPageBlockBoundsIfNeeded(
                                                    pageIndex = bookPageIndex,
                                                    triggerBlock = block,
                                                    renderedBounds = renderedBlockBounds.values,
                                                    pageContentBounds = pageContentBounds,
                                                    diagnosticsContext = cutoffDiagnosticsContext,
                                                    signatureAlreadyLogged = { signature ->
                                                        cutoffLogSignatures[signature] == true
                                                    },
                                                    markSignatureLogged = { signature ->
                                                        cutoffLogSignatures[signature] = true
                                                    }
                                                )
                                            }
                                            logAndroidEpubRenderedTablePageIfNeeded(
                                                pageIndex = bookPageIndex,
                                                renderedBounds = renderedBlockBounds.values,
                                                pageContentBounds = pageContentBounds,
                                                diagnosticsContext = cutoffDiagnosticsContext,
                                                signatureAlreadyLogged = { signature ->
                                                    cutoffLogSignatures[signature] == true
                                                },
                                                markSignatureLogged = { signature ->
                                                    cutoffLogSignatures[signature] = true
                                                }
                                            )
                                            logAndroidEpubRenderedPageGapIfNeeded(
                                                pageIndex = bookPageIndex,
                                                renderedBounds = renderedBlockBounds.values,
                                                pageContentBounds = pageContentBounds,
                                                diagnosticsContext = cutoffDiagnosticsContext,
                                                signatureAlreadyLogged = { signature ->
                                                    cutoffLogSignatures[signature] == true
                                                },
                                                markSignatureLogged = { signature ->
                                                    cutoffLogSignatures[signature] = true
                                                }
                                            )
                                        }
                                        if (block.expectedHeight > 0) {
                                            val snippet = when (block) {
                                                is ParagraphBlock -> block.content.text.take(
                                                    50
                                                )

                                                is HeaderBlock -> block.content.text.take(
                                                    50
                                                )

                                                is QuoteBlock -> block.content.text.take(
                                                    50
                                                )

                                                is ListItemBlock -> block.content.text.take(
                                                    50
                                                )

                                                is TextContentBlock -> block.content.text.take(
                                                    50
                                                )

                                                else -> "Non-text content"
                                            }

                                            checkLayoutMismatch(
                                                blockIndex = block.blockIndex,
                                                blockType = block::class.simpleName
                                                    ?: "Block",
                                                expectedHeight = block.expectedHeight,
                                                actualHeight = actualHeight,
                                                textSnippet = snippet,
                                                diagnostics = buildString {
                                                    append("page=")
                                                    append(bookPageIndex)
                                                    append(", width=")
                                                    append(coordinates.size.width)
                                                    append("px, styleWidth=")
                                                    append(block.style.width)
                                                    append(", maxWidth=")
                                                    append(block.style.maxWidth)
                                                    append(", margin=")
                                                    append(block.style.margin)
                                                    append(", padding=")
                                                    append(block.style.padding)
                                                    append(", borders=(")
                                                    append(block.style.borderLeft?.width ?: 0.dp)
                                                    append(", ")
                                                    append(block.style.borderTop?.width ?: 0.dp)
                                                    append(", ")
                                                    append(block.style.borderRight?.width ?: 0.dp)
                                                    append(", ")
                                                    append(block.style.borderBottom?.width ?: 0.dp)
                                                    append(")")
                                                    when (block) {
                                                        is ParagraphBlock -> {
                                                            append(", start=")
                                                            append(block.startCharOffsetInSource)
                                                            append(", end=")
                                                            append(block.endCharOffsetInSource)
                                                            append(", chars=")
                                                            append(block.content.length)
                                                            append(", textAlign=")
                                                            append(block.textAlign)
                                                        }

                                                        is HeaderBlock -> {
                                                            append(", start=")
                                                            append(block.startCharOffsetInSource)
                                                            append(", end=")
                                                            append(block.endCharOffsetInSource)
                                                            append(", chars=")
                                                            append(block.content.length)
                                                            append(", textAlign=")
                                                            append(block.textAlign)
                                                        }

                                                        is QuoteBlock -> {
                                                            append(", start=")
                                                            append(block.startCharOffsetInSource)
                                                            append(", end=")
                                                            append(block.endCharOffsetInSource)
                                                            append(", chars=")
                                                            append(block.content.length)
                                                            append(", textAlign=")
                                                            append(block.textAlign)
                                                        }

                                                        is ListItemBlock -> {
                                                            append(", start=")
                                                            append(block.startCharOffsetInSource)
                                                            append(", end=")
                                                            append(block.endCharOffsetInSource)
                                                            append(", chars=")
                                                            append(block.content.length)
                                                        }

                                                        is TextContentBlock -> {
                                                            append(", chars=")
                                                            append(block.content.length)
                                                        }

                                                        else -> Unit
                                                    }
                                                },
                                                tolerance = 2
                                            )
                                        }
                                    }

                                val blockModifier = remember(block.style, density, block is ImageBlock) {
                                    val outer = marginModifier.then(styleModifier)
                                    (if (block is ImageBlock) outer else outer.androidEpubNaturalHeight())
                                        .readerRelativeOffset(block.style)
                                }
                                Box(modifier = diagnosticModifier.then(blockModifier)) {
                                    val paddingModifier = Modifier.padding(
                                        start = block.style.padding.left.coerceAtLeast(
                                            0.dp
                                        ) + (block.style.borderLeft?.width ?: 0.dp),
                                        top = block.style.padding.top.coerceAtLeast(
                                            0.dp
                                        ) + (block.style.borderTop?.width ?: 0.dp),
                                        end = block.style.padding.right.coerceAtLeast(
                                            0.dp
                                        ) + (block.style.borderRight?.width
                                            ?: 0.dp),
                                        bottom = block.style.padding.bottom.coerceAtLeast(
                                            0.dp
                                        ) + (block.style.borderBottom?.width
                                            ?: 0.dp)
                                    ).then(
                                        if (block.style.horizontalAlign != "center") widthModifier else Modifier.fillMaxWidth()
                                    )

                                    block.style.backgroundImage
                                        ?.trim()
                                        ?.takeIf { it.isNotBlank() && !it.contains("gradient(", ignoreCase = true) }
                                        ?.let { backgroundImagePath ->
                                            val backgroundFile = remember(backgroundImagePath) { File(backgroundImagePath) }
                                            AsyncImage(
                                                model = if (backgroundFile.exists()) backgroundFile else backgroundImagePath,
                                                contentDescription = null,
                                                modifier = Modifier.matchParentSize(),
                                                contentScale = imageContentScale(block.style),
                                                colorFilter = LocalEInkImageColorFilter.current
                                            )
                                        }

                                    @Suppress("DEPRECATION") when (block) {
                                        is ChantScoreBlock -> NativeChantScore(block, textStyle, paddingModifier)
                                        is ParagraphBlock -> {
                                            val paragraphStyle = textStyle.copy(
                                                textAlign = block.textAlign
                                                    ?: textStyle.textAlign
                                            )
                                            val searchHighlighted =
                                                highlightSearchMatch(block, searchMark, searchHighlightColor)
                                            val speechPaint = if (drawSpeech) {
                                                paragraphSpeechPaint(block, pageSpeech!!, ttsHighlightColor, wordAtPlayback!!)
                                            } else null
                                            val finalContent = if (drawSpeech) searchHighlighted
                                                else searchHighlighted.withPlaybackFragmentBackground(
                                                    fragment = ttsHighlightInfo,
                                                    blockCfi = block.cfi,
                                                    blockStartAbs = block.startCharOffsetInSource,
                                                    blockLength = searchHighlighted.length,
                                                    color = ttsHighlightColor
                                                )

                                            TextWithEmphasis(
                                                text = finalContent,
                                                speechPaint = speechPaint,
                                                style = paragraphStyle,
                                                modifier = paddingModifier,
                                                pageIndex = bookPageIndex,
                                                textMeasurer = textMeasurer,
                                                onLinkClick = onLinkClickCallback,
                                                onGeneralTap = onGeneralTapCallback,
                                                block = block,
                                                userHighlights = pageUserHighlights.highlights,
                                                highlightRanges = pageUserHighlights.rangesForBlock(block.blockIndex),
                                                noteBadgeEndOffsets = pageUserHighlights.noteBadgeEndsForBlock(block.blockIndex),
                                                activeSelection = selectionState.active,
                                                onSelectionChange = handleWordPress,
                                                onHighlightClick = { highlight, _ ->
                                                    onNoteRequested(highlight)
                                                    selectionState.active = null
                                                },
                                                isDarkTheme = isDarkTheme,
                                                themeBackgroundColor = effectiveBg,
                                                themeTextColor = effectiveText,
                                                pageContentBoundsProvider = pageContentBoundsProvider,
                                                isPreview = onOverviewPageSelected != null,
                                                cutoffDiagnosticsEnabled = cutoffDiagnosticsEnabled,
                                                cutoffDiagnosticsContext = cutoffDiagnosticsContext,
                                                onRegisterLayout = { layout, coords ->
                                                    if (block.cfi != null) blockLayoutMap["${block.cfi}_$bookPageIndex"] =
                                                        Triple(
                                                            layout,
                                                            coords,
                                                            block
                                                        )
                                                })
                                        }

                                        is HeaderBlock -> {
                                            val style = createHeaderTextStyle(
                                                baseStyle = textStyle,
                                                level = block.level,
                                                textAlign = block.textAlign
                                            )
                                            val searchHighlighted =
                                                highlightSearchMatch(block, searchMark, searchHighlightColor)
                                                val finalContent = searchHighlighted.withPlaybackFragmentBackground(
                                                    fragment = ttsHighlightInfo,
                                                    blockCfi = block.cfi,
                                                    blockStartAbs = block.startCharOffsetInSource,
                                                    blockLength = searchHighlighted.length,
                                                    color = ttsHighlightColor
                                                )
                                            TextWithEmphasis(
                                                text = finalContent,
                                                style = style,
                                                modifier = paddingModifier,
                                                pageIndex = bookPageIndex,
                                                textMeasurer = textMeasurer,
                                                onLinkClick = onLinkClickCallback,
                                                onGeneralTap = onGeneralTapCallback,
                                                block = block,
                                                userHighlights = pageUserHighlights.highlights,
                                                highlightRanges = pageUserHighlights.rangesForBlock(block.blockIndex),
                                                noteBadgeEndOffsets = pageUserHighlights.noteBadgeEndsForBlock(block.blockIndex),
                                                activeSelection = selectionState.active,
                                                onSelectionChange = handleWordPress,
                                                onHighlightClick = { highlight, _ ->
                                                    onNoteRequested(highlight)
                                                    selectionState.active = null
                                                },
                                                isDarkTheme = isDarkTheme,
                                                themeBackgroundColor = effectiveBg,
                                                themeTextColor = effectiveText,
                                                pageContentBoundsProvider = pageContentBoundsProvider,
                                                isPreview = onOverviewPageSelected != null,
                                                cutoffDiagnosticsEnabled = cutoffDiagnosticsEnabled,
                                                cutoffDiagnosticsContext = cutoffDiagnosticsContext,
                                                onRegisterLayout = { layout, coords ->
                                                    if (block.cfi != null) blockLayoutMap["${block.cfi}_$bookPageIndex"] =
                                                        Triple(
                                                            layout,
                                                            coords,
                                                            block
                                                        )
                                                })
                                        }

                                        is QuoteBlock -> {
                                            val quoteStyle = textStyle.copy(
                                                textAlign = block.textAlign
                                                    ?: textStyle.textAlign
                                            )
                                            val quoteModifier =
                                                paddingModifier.padding(start = 16.dp)
                                            val searchHighlighted =
                                                highlightSearchMatch(block, searchMark, searchHighlightColor)
                                                val finalContent = searchHighlighted.withPlaybackFragmentBackground(
                                                    fragment = ttsHighlightInfo,
                                                    blockCfi = block.cfi,
                                                    blockStartAbs = block.startCharOffsetInSource,
                                                    blockLength = searchHighlighted.length,
                                                    color = ttsHighlightColor
                                                )
                                            TextWithEmphasis(
                                                text = finalContent,
                                                style = quoteStyle,
                                                modifier = quoteModifier,
                                                pageIndex = bookPageIndex,
                                                textMeasurer = textMeasurer,
                                                onLinkClick = onLinkClickCallback,
                                                onGeneralTap = onGeneralTapCallback,
                                                block = block,
                                                userHighlights = pageUserHighlights.highlights,
                                                highlightRanges = pageUserHighlights.rangesForBlock(block.blockIndex),
                                                noteBadgeEndOffsets = pageUserHighlights.noteBadgeEndsForBlock(block.blockIndex),
                                                activeSelection = selectionState.active,
                                                onSelectionChange = handleWordPress,
                                                onHighlightClick = { highlight, _ ->
                                                    onNoteRequested(highlight)
                                                    selectionState.active = null
                                                },
                                                isDarkTheme = isDarkTheme,
                                                themeBackgroundColor = effectiveBg,
                                                themeTextColor = effectiveText,
                                                pageContentBoundsProvider = pageContentBoundsProvider,
                                                isPreview = onOverviewPageSelected != null,
                                                cutoffDiagnosticsEnabled = cutoffDiagnosticsEnabled,
                                                cutoffDiagnosticsContext = cutoffDiagnosticsContext,
                                                onRegisterLayout = { layout, coords ->
                                                    if (block.cfi != null) blockLayoutMap["${block.cfi}_$bookPageIndex"] =
                                                        Triple(
                                                            layout,
                                                            coords,
                                                            block
                                                        )
                                                })
                                        }

                                        is ListItemBlock -> {
                                            Row(
                                                modifier = paddingModifier,
                                                verticalAlignment = Alignment.Top
                                            ) {
                                                val markerAreaModifier =
                                                    Modifier.width(NATIVE_LIST_MARKER_AREA_WIDTH_DP.dp)
                                                        .padding(end = NATIVE_LIST_MARKER_END_PADDING_DP.dp)
                                                val itemMarkerImage = block.itemMarkerImage
                                                val itemMarker = block.itemMarker

                                                if (itemMarkerImage != null) {
                                                    val imageRequest =
                                                        Builder(LocalContext.current).data(
                                                            File(
                                                                itemMarkerImage
                                                            )
                                                        ).crossfade(true).build()
                                                    val imageSize = with(density) {
                                                        nativeListMarkerImageSizeSp(textStyle.fontSize.value).sp.toDp()
                                                    }

                                                    AsyncImage(
                                                        model = imageRequest,
                                                        contentDescription = stringResource(R.string.content_desc_list_item_marker),
                                                        modifier = markerAreaModifier.height(
                                                            imageSize
                                                        ),
                                                        alignment = Alignment.CenterEnd,
                                                        contentScale = ContentScale.FillHeight
                                                    )
                                                } else if (itemMarker != null) {
                                                    Text(
                                                        text = itemMarker,
                                                        style = textStyle.copy(
                                                            textAlign = TextAlign.End
                                                        ),
                                                        modifier = markerAreaModifier
                                                    )
                                                }
                                                val searchHighlighted =
                                                    highlightSearchMatch(block, searchMark, searchHighlightColor)
                                                    val finalContent = searchHighlighted.withPlaybackFragmentBackground(
                                                        fragment = ttsHighlightInfo,
                                                        blockCfi = block.cfi,
                                                        blockStartAbs = block.startCharOffsetInSource,
                                                        blockLength = searchHighlighted.length,
                                                        color = ttsHighlightColor
                                                    )
                                                TextWithEmphasis(
                                                    text = finalContent,
                                                    style = textStyle,
                                                    modifier = Modifier.weight(1f),
                                                    pageIndex = bookPageIndex,
                                                    textMeasurer = textMeasurer,
                                                    onLinkClick = onLinkClickCallback,
                                                    onGeneralTap = onGeneralTapCallback,
                                                    block = block,
                                                    userHighlights = pageUserHighlights.highlights,
                                                    highlightRanges = pageUserHighlights.rangesForBlock(block.blockIndex),
                                                    noteBadgeEndOffsets = pageUserHighlights.noteBadgeEndsForBlock(block.blockIndex),
                                                    activeSelection = selectionState.active,
                                                    onSelectionChange = handleWordPress,
                                                    onHighlightClick = { highlight, _ ->
                                                        onNoteRequested(highlight)
                                                        selectionState.active = null
                                                    },
                                                    isDarkTheme = isDarkTheme,
                                                    themeBackgroundColor = effectiveBg,
                                                    themeTextColor = effectiveText,
                                                    pageContentBoundsProvider = pageContentBoundsProvider,
                                                    isPreview = onOverviewPageSelected != null,
                                                    cutoffDiagnosticsEnabled = cutoffDiagnosticsEnabled,
                                                    cutoffDiagnosticsContext = cutoffDiagnosticsContext,
                                                    onRegisterLayout = { layout, coords ->
                                                        if (block.cfi != null) blockLayoutMap["${block.cfi}_$bookPageIndex"] =
                                                            Triple(
                                                                layout,
                                                                coords,
                                                                block
                                                            )
                                                    })
                                            }
                                        }

                                        is WrappingContentBlock -> {
                                            WrappingContentLayout(
                                                pageHighlights = pageUserHighlights,
                                                onHighlightClick = { highlight, _ ->
                                                    onNoteRequested(highlight)
                                                    selectionState.active = null
                                                },
                                                block = block,
                                                textStyle = textStyle,
                                                imageSizeMultiplier = imageSizeMultiplier,
                                                hideImages = hideImages,
                                                modifier = paddingModifier,
                                                searchMark = searchMark,
                                                ttsHighlightInfo = ttsHighlightInfo,
                                                searchHighlightColor = searchHighlightColor,
                                                ttsHighlightColor = ttsHighlightColor,
                                                isDarkTheme = isDarkTheme,
                                                themeBackgroundColor = effectiveBg,
                                                themeTextColor = effectiveText,
                                                onLinkClick = onLinkClickCallback,
                                                onGeneralTap = onGeneralTapCallback
                                            )
                                        }

                                        is FlexContainerBlock -> {
                                            // One argument list for both flex directions: an item that opts out of
                                            // stretch is wrapped in its own alignment box instead of repeating
                                            // these parameters at each call site.
                                            // The paginator reserved each child's margins as part of the
                                            // container's height (`childrenWithFlexMargins`), and a browser draws
                                            // them around the child, so they are painted here. A column of a plain
                                            // wrapper keeps the publication's paragraph spacing this way; without it
                                            // Exhalation's copyright page collapsed into one block of text.
                                            val flexChildren = block.childrenWithFlexMargins()
                                            val renderFlexChild: @Composable (ContentBlock) -> Unit = { childBlock ->
                                                val childMargin = childBlock.style.margin
                                                val centersOnMargins = childBlock.style.horizontalAlign == "center"
                                                Box(
                                                    modifier = Modifier.padding(
                                                        start = if (centersOnMargins) 0.dp else childMargin.left.coerceAtLeast(0.dp),
                                                        end = if (centersOnMargins) 0.dp else childMargin.right.coerceAtLeast(0.dp),
                                                        top = childMargin.top.coerceAtLeast(0.dp),
                                                        bottom = childMargin.bottom.coerceAtLeast(0.dp)
                                                    )
                                                ) {
                                                RenderFlexChildBlock(
                                                            childBlock = childBlock,
                                                            textStyle = textStyle,
                                                            imageSizeMultiplier = imageSizeMultiplier,
                                                            hideImages = hideImages,
                                                            searchMark = searchMark,
                                                            searchHighlightColor = searchHighlightColor,
                                                            ttsHighlightInfo = ttsHighlightInfo,
                                                            ttsHighlightColor = ttsHighlightColor,
                                                            textMeasurer = textMeasurer,
                                                            onLinkClickCallback = onLinkClickCallback,
                                                            onGeneralTapCallback = onGeneralTapCallback,
                                                            pageHighlights = pageUserHighlights,
                                                            activeSelection = selectionState.active,
                                                            onSelectionChange = handleWordPress,
                                                            onHighlightClick = { highlight, _ ->
                                                                onNoteRequested(highlight)
                                                                selectionState.active =
                                                                    null
                                                            },
                                                            isDarkTheme = isDarkTheme,
                                                            themeBackgroundColor = effectiveBg,
                                                            themeTextColor = effectiveText,
                                                            blockLayoutMap = blockLayoutMap,
                                                            density = density,
                                                            imageLoader = imageLoader,
                                                            pageIndex = bookPageIndex
                                                )
                                                }
                                            }

                                            if (block.style.isFlexRow) {
                                                val horizontalArrangement = nativeFlexRowHorizontalArrangement(
                                                    block.style.justifyContent,
                                                    block.style.flexMainAxisGap
                                                )
                                                val verticalAlignment = nativeFlexRowVerticalAlignment(block.style.alignItems)
                                                if (block.style.display == "reader-chant-flow") {
                                                    FlowRow(
                                                        modifier = paddingModifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalArrangement = Arrangement.Bottom,
                                                        content = { flexChildren.forEach { childBlock -> renderFlexChild(childBlock) } }
                                                    )
                                                } else {
                                                    Row(
                                                        modifier = paddingModifier.fillMaxWidth(),
                                                        horizontalArrangement = horizontalArrangement,
                                                        verticalAlignment = verticalAlignment
                                                    ) {
                                                        flexChildren.forEach { childBlock ->
                                                            if (childBlock.style.hasSelfAlignment()) {
                                                                val alignment = nativeFlexRowChildVerticalAlignment(
                                                                    childBlock.style.alignSelf,
                                                                    block.style.alignItems
                                                                )
                                                                Box(modifier = Modifier.align(alignment)) {
                                                                    renderFlexChild(childBlock)
                                                                }
                                                            } else {
                                                                renderFlexChild(childBlock)
                                                            }
                                                        }
                                                    }
                                                }
                                            } else {
                                                val verticalArrangement = nativeFlexColumnVerticalArrangement(
                                                    block.style.justifyContent,
                                                    block.style.flexMainAxisGap
                                                )
                                                val horizontalAlignment = nativeFlexColumnHorizontalAlignment(block.style.alignItems)
                                                Column(
                                                    modifier = paddingModifier.fillMaxWidth(),
                                                    verticalArrangement = verticalArrangement,
                                                    horizontalAlignment = horizontalAlignment
                                                ) {
                                                    flexChildren.forEach { childBlock ->
                                                        if (childBlock.style.hasSelfAlignment()) {
                                                            val alignment = nativeFlexColumnChildAlignment(
                                                                childBlock.style.alignSelf,
                                                                block.style.alignItems
                                                            )
                                                            Box(modifier = Modifier.align(alignment)) {
                                                                renderFlexChild(childBlock)
                                                            }
                                                        } else {
                                                            renderFlexChild(childBlock)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        is MathBlock -> {
                                            if (block.isFromMathJax && ReaderExperiments.composeContent) {
                                                androidx.compose.runtime.SideEffect {
                                                    ReaderExperiments.fallback("MathJax page $bookPageIndex")
                                                }
                                            }
                                            val svgContent = block.svgContent?.takeIf { it.isNotBlank() }
                                            Timber.d(
                                                "PaginatedReader: Rendering MathBlock. Alt: '${block.altText}', Has SVG: ${svgContent != null}"
                                            )
                                            if (svgContent != null) {
                                                val nonBlankSvgContent = svgContent
                                                BoxWithConstraints(
                                                    modifier = paddingModifier
                                                ) {
                                                    val localDensity =
                                                        LocalDensity.current
                                                    val fontSizePx =
                                                        with(localDensity) {
                                                            textStyle.fontSize.toPx()
                                                        }
                                                    val containerWidthPx =
                                                        with(localDensity) {
                                                            maxWidth.roundToPx()
                                                        }
                                                    val widthPx = parseSvgDimension(
                                                        block.svgWidth,
                                                        fontSizePx,
                                                        containerWidthPx,
                                                        localDensity
                                                    )
                                                    val heightPx =
                                                        parseSvgDimension(
                                                            block.svgHeight,
                                                            fontSizePx,
                                                            containerWidthPx,
                                                            localDensity
                                                        )

                                                    var imageModifier: Modifier =
                                                        Modifier
                                                    if (widthPx != null) {
                                                        val finalWidthDp =
                                                            with(localDensity) { widthPx.toDp() }
                                                        Timber.d("Applying calculated width to MathBlock image: $finalWidthDp")
                                                        imageModifier =
                                                            imageModifier.width(
                                                                finalWidthDp
                                                            )
                                                    } else {
                                                        Timber.w("Could not calculate a specific width for MathBlock. It will fill available space.")
                                                        imageModifier =
                                                            imageModifier.fillMaxWidth()
                                                    }

                                                    if (heightPx != null) {
                                                        val finalHeightDp =
                                                            with(localDensity) { heightPx.toDp() }
                                                        Timber.d("Applying calculated height to MathBlock image: $finalHeightDp")
                                                        imageModifier =
                                                            imageModifier.height(
                                                                finalHeightDp
                                                            )
                                                    } else {
                                                        val viewBoxParts =
                                                            block.svgViewBox?.split(
                                                                ' ',
                                                                ','
                                                            )
                                                                ?.mapNotNull { it.toFloatOrNull() }
                                                        if (viewBoxParts != null && viewBoxParts.size == 4 && viewBoxParts[2] > 0) {
                                                            val aspectRatio =
                                                                viewBoxParts[3] / viewBoxParts[2]
                                                            val effectiveWidth =
                                                                widthPx
                                                                    ?: containerWidthPx.toFloat()
                                                            val finalHeightDp =
                                                                with(localDensity) { (effectiveWidth * aspectRatio).toDp() }
                                                            imageModifier =
                                                                imageModifier.height(
                                                                    finalHeightDp
                                                                )
                                                        } else {
                                                            val fallbackHeightDp =
                                                                with(localDensity) { (textStyle.fontSize.value * 3).sp.toDp() }
                                                            imageModifier =
                                                                imageModifier.height(
                                                                    fallbackHeightDp
                                                                )
                                                        }
                                                    }

                                                    val imageRequest =
                                                        Builder(LocalContext.current).data(
                                                            SvgData(
                                                                nonBlankSvgContent
                                                            )
                                                        ).listener(
                                                            onError = { _, result ->
                                                                Timber.e(
                                                                    result.throwable,
                                                                    "Coil failed to load SVG for MathBlock."
                                                                )
                                                            }).build()

                                                    val colorFilter =
                                                        if (block.isFromMathJax) ColorFilter.tint(
                                                            textStyle.color
                                                        )
                                                        else null

                                                    AsyncImage(
                                                        model = imageRequest,
                                                        contentDescription = block.altText
                                                            ?: "Equation",
                                                        modifier = imageModifier,
                                                        contentScale = ContentScale.Fit,
                                                        colorFilter = colorFilter,
                                                        imageLoader = imageLoader
                                                    )
                                                }
                                            } else {
                                                Timber.w(
                                                    "PaginatedReader: MathBlock has no SVG content, rendering alt text."
                                                )
                                                Text(
                                                    text = block.altText
                                                        ?: "[Equation not available]",
                                                    style = textStyle,
                                                    modifier = paddingModifier
                                                )
                                            }
                                        }

                                        is ImageBlock -> if (!hideImages) {
                                            val style = block.style
                                            val colorFilter = imageColorFilterFor(
                                                invert = block.style.filter == "invert(100%)",
                                                eInkFilter = LocalEInkImageColorFilter.current,
                                            )
                                            val context = LocalContext.current
                                            val imageRequest =
                                                Builder(context).data(File(block.path))
                                                    .listener(onSuccess = { _, _ ->
                                                        Timber.d(
                                                            "Coil successfully loaded image: ${block.path}"
                                                        )
                                                    }, onError = { _, result ->
                                                        Timber.e(
                                                            result.throwable,
                                                            "Coil FAILED to load image: ${block.path}"
                                                        )
                                                    }).crossfade(true).build()

                                            BoxWithConstraints(
                                                modifier = paddingModifier,
                                                contentAlignment = imageBlockContentAlignment(style)
                                            ) {
                                                val imageHeight = block.paginatedImageHeightLimit(maxHeight, density)
                                                val scaledSize = computeImageRenderSizeDp(
                                                    block = block,
                                                    density = density,
                                                    maxWidthDp = maxWidth,
                                                    imageSizeMultiplier = imageSizeMultiplier,
                                                    maxHeightDp = imageHeight
                                                )
                                                val finalImageModifier = Modifier
                                                    .then(
                                                        if (scaledSize != null) {
                                                            Modifier.width(scaledSize.first).height(scaledSize.second)
                                                        } else if (style.width.isSpecified && style.width > 0.dp) {
                                                            Modifier.width(style.width)
                                                        } else {
                                                            Modifier.fillMaxWidth()
                                                        }
                                                    )
                                                    .then(
                                                        if (scaledSize == null && style.maxWidth.isSpecified && style.maxWidth > 0.dp) {
                                                            Modifier.widthIn(max = style.maxWidth)
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                                    .then(
                                                        if (scaledSize == null) {
                                                            Modifier.height(if (imageHeight.isSpecified) imageHeight else 250.dp)
                                                        } else {
                                                            Modifier
                                                        }
                                                    )

                                                AsyncImage(
                                                    model = imageRequest,
                                                    contentDescription = block.altText
                                                        ?: "Image from EPUB",
                                                    modifier = finalImageModifier,
                                                    contentScale = imageContentScale(style),
                                                    colorFilter = colorFilter
                                                )
                                            }
                                        }

                                        is SpacerBlock -> {
                                            Box(
                                                modifier = Modifier.fillMaxWidth()
                                                    .height(block.height)
                                                    .drawCssBorders(
                                                        block.style,
                                                        density
                                                    )
                                            )
                                        }

                                        is TableBlock -> PaginatedTable(
                                            block = block,
                                            modifier = paddingModifier,
                                            placement = TablePlacement.PAGE,
                                            pageIndex = bookPageIndex,
                                            textStyle = textStyle,
                                            density = density,
                                            imageSizeMultiplier = imageSizeMultiplier,
                                            hideImages = hideImages,
                                            isDarkTheme = isDarkTheme,
                                            background = effectiveBg,
                                            foreground = effectiveText,
                                            onLinkClick = onLinkClickCallback,
                                            onGeneralTap = onGeneralTapCallback,
                                            diagnostics = if (cutoffDiagnosticsEnabled) {
                                                TableCutoffDiagnostics(pageContentBoundsProvider, cutoffDiagnosticsContext, cutoffLogSignatures)
                                            } else null
                                        )
                                    }
                                }
                            }
                        }
                        }
                    } else {
                        var chapterInfo by remember {
                            mutableStateOf<Pair<String, Int?>?>(null)
                        }
                        LaunchedEffect(bookPageIndex) {
                            chapterInfo = onGetChapterInfo(bookPageIndex)
                        }

                        ChapterLoadingPlaceholder(title = chapterInfo?.first)
                    }
                }
            }
            if (readingBookmarkSpread != null) {
                Box(Modifier.align(androidx.compose.ui.AbsoluteAlignment.TopRight)) {
                    bookmarkCorner(readingBookmarkSpread)
                }
            }
        }
    }

    // The host owns opening and reflow feedback. A new paginator starts loading
    // before the host receives its restoration callback.
    if (!uiState.isLoading) {
        Timber.tag("ReflowPaginationDiag").d("PaginatedReaderContent: isLoading=false, totalPageCount=${uiState.totalPageCount}")
        if (uiState.totalPageCount > 0) {

            val rootCoords = remember { mutableStateOf<LayoutCoordinates?>(null) }
            Box(modifier = Modifier.fillMaxSize().onGloballyPositioned { rootCoords.value = it }.then(handleDrags.magnifierModifier())) {
                run {
                    // The pager mirror the curl has to cancel: reverseLayout plus the
                    // extra placeRelative flip an Rtl host applies. See
                    // sharedPaginatedPagerRightToLeft.
                    val pagerRightToLeft = sharedPaginatedPagerRightToLeft(
                        reverseLayout = isRightToLeftPagination,
                        layoutDirectionIsRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                    )
                    val gutterPx = with(LocalDensity.current) { spreadGutterDp.dp.toPx() }
                    val faces = remember(pagerState) { SpreadFaces() }
                    val retainedStyle = ReaderExperiments.pager.style(io.github.fpqc.doxa.shared.ui.LocalPageTurnStyle.current?.style)
                    fun Modifier.readerFace(index: Int, retained: io.github.fpqc.composecontent.ResidentMotion? = null) =
                        realisticBookPage(
                            pagerState, index, effectiveBg, isDarkTheme, pageTurnTouchY,
                            pageTextureBitmap, pageTextureAlpha,
                            spineCreaseEnabled = isTwoPageSpread,
                            faces = faces.takeIf { isTwoPageSpread },
                            spreadGutterPx = gutterPx,
                            pagerRightToLeft = pagerRightToLeft,
                            retained = retained,
                            retainedStyle = if (retained == null) null else retainedStyle,
                        )
                    EpubOverviewPager(
                        chrome = readout.overview,
                        jump = paginatedJump,
                        retainedPageModifier = { index, motion -> Modifier.readerFace(index, motion) },
                        turnAnimation = residentTurnAnimation,
                        taps = taps,
                        state = pagerState,
                        modifier = Modifier.fillMaxSize().onGloballyPositioned { coords ->
                            pagerWindowBounds =
                                Rect(coords.positionInWindow(), coords.size.toSize())
                        }.pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val down = event.changes.firstOrNull { it.pressed }
                                    if (down != null) {
                                        if (latestTwoPageSpread.value) spreadTap.record(down.position)
                                        pageTurnTouchY = down.position.y
                                    }
                                }
                            }
                        },
                        pageForSlot = paginatedJump.pageForSlot,
                        readingPageModifier = { index ->
                            if (!isPageTurnAnimationEnabled) Modifier else {
                                val order = Modifier.zIndex(pagerState.currentPage - index + pagerState.currentPageOffsetFraction)
                                if (paginatedJump.pageForSlot != null) order else order.readerFace(index)
                            }
                        },
                        bookmarkCorner = bookmarkCorner,
                        onSelect = onOverviewPageSelected,
                        animationMillis = overviewAnimationMillis,
                        reverseLayout = isRightToLeftPagination
                    ) { spreadIndex, reading ->
                        val spreadBookPages = spreads.visibleBookPagesForDisplay(
                            spreadIndex = spreadIndex,
                            totalBookPages = totalBookPageCount,
                            isTwoPageSpread = isTwoPageSpread,
                            isRightToLeft = isRightToLeftPagination
                        )
                        if (BuildConfig.DEBUG) LaunchedEffect(spreadIndex, totalBookPageCount, isTwoPageSpread) {
                            Timber.tag(EpubSpreadBlinkTag).d(
                                "spread_slot spread=$spreadIndex books=$spreadBookPages totalBook=$totalBookPageCount twoPage=$isTwoPageSpread"
                            )
                        }
                        readout.Frame(
                            spreadIndex, horizontalPadding,
                            paper = Modifier.background(effectiveBg).then(pageTextureModifier),
                        ) {
                            // Capture the first book page before any pager zoom or curl, even in RTL.
                            val preview = captureOverviewPage(spreadIndex)
                            if (!isTwoPageSpread) {
                                if (spreadBookPages.isNotEmpty()) SpreadBookPage(
                                    bookPageIndex = spreadBookPages.first(),
                                    previewModifier = preview,
                                    containerModifier = Modifier.fillMaxSize(),
                                    readingBookmarkSpread = spreadIndex.takeIf { reading }
                                )
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val rightPage = if (LocalLayoutDirection.current == LayoutDirection.Rtl) spreadBookPages.firstOrNull() else spreadBookPages.lastOrNull()
                                    spreadBookPages.forEachIndexed { index, bookPage ->
                                        if (index > 0) {
                                            SpreadGutter(spreadGutterDp, reading) {
                                                selectionState.active = null
                                                taps.tap(null)
                                            }
                                        }
                                        key(bookPage) {
                                            SpreadBookPage(
                                                bookPageIndex = bookPage,
                                                previewModifier = if (bookPage == spreadBookPages.minOrNull()) preview else Modifier,
                                                containerModifier = Modifier.weight(1f).fillMaxHeight(),
                                                readingBookmarkSpread = spreadIndex.takeIf { reading && bookPage == rightPage }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                PaginatedPageOverlay(
                    state = selectionState,
                    root = rootCoords,
                    spreads = spreads,
                    pagerState = pagerState,
                    isTwoPageSpread = isTwoPageSpread,
                    totalBookPageCount = totalBookPageCount,
                    onGetChapterIndex = onGetChapterIndex,
                    onWordSelectedForAiDefinition = onWordSelectedForAiDefinition,
                    onTranslate = onTranslate,
                    onSearch = onSearch,
                    onStartTtsFromSelection = onStartTtsFromSelection,
                    onNoteRequested = onNoteRequested,
                    chapterHighlightIndexes = chapterHighlightIndexes,
                    onHighlightCreated = onHighlightCreated,
                    onHighlightRecolored = onHighlightRecolored,
                    activeHighlightPalette = activeHighlightPalette,
                    onOpenPaletteManager = onOpenPaletteManager,
                )

            }
        } else {
            Timber.w("Book has no pages to display.")
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.msg_book_no_content))
            }
        }
    }
}

@Composable
internal fun ChapterLoadingPlaceholder(title: String?) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 64.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (title != null) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                )
                Spacer(Modifier.height(16.dp))
            }
            CircularProgressIndicator()
            Spacer(Modifier.height(16.dp))
            Text(
                text = "Preparing chapter.",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
            )
        }
    }
}

@Composable
internal fun RenderFlexChildBlock(
    childBlock: ContentBlock,
    textStyle: TextStyle,
    imageSizeMultiplier: Float,
    hideImages: Boolean = false,
    searchMark: EpubSearchMark?,
    searchHighlightColor: Color,
    ttsHighlightInfo: SharedPlaybackFragment?,
    ttsHighlightColor: Color,
    textMeasurer: TextMeasurer,
    onLinkClickCallback: (String) -> Unit,
    onGeneralTapCallback: (Offset) -> Unit,
    pageHighlights: PaginatedPageHighlights,
    activeSelection: PaginatedSelection?,
    onSelectionChange: (PaginatedSelection?) -> Unit,
    onHighlightClick: (UserHighlight, Rect) -> Unit,
    isDarkTheme: Boolean,
    themeBackgroundColor: Color,
    themeTextColor: Color,
    blockLayoutMap: MutableMap<String, Triple<TextLayoutResult, LayoutCoordinates, TextContentBlock>>,
    density: Density,
    imageLoader: ImageLoader,
    pageIndex: Int,
    registerStableLayoutKey: Boolean = false
) {
    @Composable
    fun renderTextBlock(block: TextContentBlock) {
        val searchHighlighted =
            highlightSearchMatch(block, searchMark, searchHighlightColor)
        val finalContent = searchHighlighted.withPlaybackFragmentBackground(
            fragment = ttsHighlightInfo,
            blockCfi = block.cfi,
            blockStartAbs = block.startCharOffsetInSource,
            blockLength = searchHighlighted.length,
            color = ttsHighlightColor
        )

        // Keyed on cheap values, never on `block` itself: a `TextContentBlock` compares its whole
        // `AnnotatedString` graph, and this composition path is where the reader spends its frames
        // (docs/crashlytics-triage.md#131/#138).
        val headerLevel = (block as? HeaderBlock)?.level
        val blockTextAlign = when (block) {
            is HeaderBlock -> block.textAlign
            is ParagraphBlock -> block.textAlign
            is QuoteBlock -> block.textAlign
            is ListItemBlock -> null
        }
        val finalStyle = remember(textStyle, headerLevel, blockTextAlign) {
            when {
                headerLevel != null -> createHeaderTextStyle(
                    baseStyle = textStyle,
                    level = headerLevel,
                    textAlign = blockTextAlign
                )
                // `copy(textAlign = textStyle.textAlign)` when the block has no alignment would be an
                // equal-but-new instance on every pass; returning the base style is equivalent.
                blockTextAlign != null -> textStyle.copy(textAlign = blockTextAlign)
                else -> textStyle
            }
        }

        // `onGloballyPositioned` reads this callback during the layout pass, so it has to see the
        // current block/page — but handing down a freshly allocated lambda made
        // `TextWithEmphasis`'s group "changed" on every pass (the composer's `changedInstance` on
        // this argument was where a scroll ANR was sampled) and re-created its
        // `onGloballyPositioned` modifier node each time. The reads go through
        // `rememberUpdatedState` instead, so the instance handed down is stable
        // (docs/crashlytics-triage.md#138).
        val layoutBlock by rememberUpdatedState(block)
        val layoutPageIndex by rememberUpdatedState(pageIndex)
        val layoutMap by rememberUpdatedState(blockLayoutMap)
        val registerLayout = remember(registerStableLayoutKey) {
            { layout: TextLayoutResult, coords: LayoutCoordinates ->
                val currentBlock = layoutBlock
                val cfi = currentBlock.cfi
                if (cfi != null) {
                    val currentPageIndex = layoutPageIndex
                    val key = if (registerStableLayoutKey) {
                        textBlockLayoutKey(cfi, currentPageIndex, currentBlock)
                    } else {
                        legacyTextBlockLayoutKey(cfi, currentPageIndex)
                    }
                    layoutMap[key] = Triple(layout, coords, currentBlock)
                }
            }
        }

        TextWithEmphasis(
            text = finalContent,
            style = finalStyle,
            modifier = Modifier,
            pageIndex = pageIndex,
            textMeasurer = textMeasurer,
            onLinkClick = onLinkClickCallback,
            onGeneralTap = onGeneralTapCallback,
            block = block,
            // Only the text leaf owns offsets. Container indices can never address a nested list item.
            userHighlights = pageHighlights.highlights,
            highlightRanges = pageHighlights.rangesForBlock(block.blockIndex),
            noteBadgeEndOffsets = pageHighlights.noteBadgeEndsForBlock(block.blockIndex),
            activeSelection = activeSelection,
            onSelectionChange = onSelectionChange,
            onHighlightClick = onHighlightClick,
            isDarkTheme = isDarkTheme,
            themeBackgroundColor = themeBackgroundColor,
            themeTextColor = themeTextColor,
            onRegisterLayout = registerLayout
        )
    }

    when (childBlock) {
        is ListItemBlock -> {
            Row(modifier = Modifier, verticalAlignment = Alignment.Top) {
                val markerAreaModifier = Modifier
                    .width(NATIVE_LIST_MARKER_AREA_WIDTH_DP.dp)
                    .padding(end = NATIVE_LIST_MARKER_END_PADDING_DP.dp)
                val itemMarkerImage = childBlock.itemMarkerImage
                val itemMarker = childBlock.itemMarker

                if (itemMarkerImage != null) {
                    val imageRequest =
                        Builder(LocalContext.current).data(nativeVerticalImageModelData(itemMarkerImage))
                            .crossfade(true).build()
                    val imageSize = with(density) { nativeListMarkerImageSizeSp(textStyle.fontSize.value).sp.toDp() }

                    AsyncImage(
                        model = imageRequest,
                        contentDescription = stringResource(R.string.content_desc_list_item_marker),
                        modifier = markerAreaModifier.height(imageSize),
                        alignment = Alignment.CenterEnd,
                        contentScale = ContentScale.FillHeight
                    )
                } else if (itemMarker != null) {
                    Text(
                        text = itemMarker,
                        style = textStyle.copy(textAlign = TextAlign.End),
                        modifier = markerAreaModifier
                    )
                }

                // Reuse text rendering logic
                renderTextBlock(childBlock)
            }
        }

        is ParagraphBlock -> renderTextBlock(childBlock)
        is HeaderBlock -> renderTextBlock(childBlock)
        is QuoteBlock -> renderTextBlock(childBlock)
        is TextContentBlock -> renderTextBlock(childBlock)
        is ImageBlock -> if (!hideImages) {
            val style = childBlock.style
            val colorFilter = imageColorFilterFor(
                invert = childBlock.style.filter == "invert(100%)",
                eInkFilter = LocalEInkImageColorFilter.current,
            )

            BoxWithConstraints(contentAlignment = imageBlockContentAlignment(style)) {
                val scaledSize = computeImageRenderSizeDp(
                    block = childBlock,
                    density = density,
                    maxWidthDp = maxWidth,
                    imageSizeMultiplier = imageSizeMultiplier,
                    maxHeightDp = boundedImageMaxHeightDp(
                        boxMaxHeight = maxHeight,
                        density = density,
                        expectedHeightPx = childBlock.expectedHeight
                    )
                )
                val imageModifier = Modifier
                    .then(
                        if (scaledSize != null) {
                            Modifier.width(scaledSize.first).height(scaledSize.second)
                        } else if (style.width != Dp.Unspecified && style.width > 0.dp) {
                            Modifier.width(style.width)
                        } else {
                            Modifier.fillMaxWidth()
                        }
                    )
                    .then(
                        if (scaledSize == null && style.maxWidth != Dp.Unspecified && style.maxWidth > 0.dp) {
                            Modifier.widthIn(max = style.maxWidth)
                        } else {
                            Modifier
                        }
                    )
                    .then(
                        if (scaledSize == null) {
                            if (childBlock.expectedHeight > 0) {
                                Modifier.height(with(density) { (childBlock.expectedHeight * imageSizeMultiplier).toDp() })
                            } else {
                                Modifier.height(250.dp)
                            }
                        } else {
                            Modifier
                        }
                    )

                AsyncImage(
                    model = Builder(LocalContext.current).data(nativeVerticalImageModelData(childBlock.path)).crossfade(true)
                        .build(),
                    contentDescription = childBlock.altText,
                    modifier = imageModifier,
                    contentScale = imageContentScale(childBlock.style),
                    colorFilter = colorFilter,
                    imageLoader = imageLoader
                )
            }
        }

        is SpacerBlock -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(childBlock.height)
                    .drawCssBorders(childBlock.style, density)
            )
        }

        is TableBlock -> PaginatedTable(
            block = childBlock,
            modifier = Modifier.fillMaxWidth(),
            placement = TablePlacement.FLEX,
            pageIndex = pageIndex,
            textStyle = textStyle,
            density = density,
            imageSizeMultiplier = imageSizeMultiplier,
            hideImages = hideImages,
            isDarkTheme = isDarkTheme,
            background = themeBackgroundColor,
            foreground = themeTextColor,
            onLinkClick = onLinkClickCallback,
            onGeneralTap = onGeneralTapCallback
        )

        is FlexContainerBlock -> {
            val content: @Composable () -> Unit = {
                childBlock.children.forEach { nested ->
                    RenderFlexChildBlock(
                        childBlock = nested,
                        textStyle = textStyle,
                        imageSizeMultiplier = imageSizeMultiplier,
                        hideImages = hideImages,
                        searchMark = searchMark,
                        searchHighlightColor = searchHighlightColor,
                        ttsHighlightInfo = ttsHighlightInfo,
                        ttsHighlightColor = ttsHighlightColor,
                        textMeasurer = textMeasurer,
                        onLinkClickCallback = onLinkClickCallback,
                        onGeneralTapCallback = onGeneralTapCallback,
                        pageHighlights = pageHighlights,
                        activeSelection = activeSelection,
                        onSelectionChange = onSelectionChange,
                        onHighlightClick = onHighlightClick,
                        isDarkTheme = isDarkTheme,
                        themeBackgroundColor = themeBackgroundColor,
                        themeTextColor = themeTextColor,
                        blockLayoutMap = blockLayoutMap,
                        density = density,
                        imageLoader = imageLoader,
                        pageIndex = pageIndex,
                        registerStableLayoutKey = registerStableLayoutKey
                    )
                }
            }
            if (childBlock.style.flexDirection == "row") {
                Row { content() }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
            }
        }

        else -> {
            Timber.w(
                "FlexContainerBlock child type still not supported: ${childBlock::class.simpleName}"
            )
        }
    }
}

@Composable
fun Modifier.drawCssBorders(
    blockStyle: BlockStyle,
    @Suppress("unused") density: Density
): Modifier = sharedNativeCssBox(blockStyle)

// The physical center of a spread belongs to the controls zone. Leave the
// overview's selection layer in charge while the pages are scaled down.
@Composable
internal fun SpreadGutter(widthDp: Float, reading: Boolean, onControls: () -> Unit) {
    val latest = rememberUpdatedState(onControls)
    val gap = Modifier.width(widthDp.dp).fillMaxHeight()
    Spacer(if (reading) gap.pointerInput(Unit) {
        detectTapGestures(onTap = { latest.value() })
    } else gap)
}

/** Page placement includes the collapsed top margin and both padded borders.
 * The image box is inside those insets. Match Compose's per-side pixel rounding. */
internal fun ImageBlock.paginatedImageHeightLimit(boxMaxHeight: Dp, density: Density): Dp = with(density) {
    val measured = if (expectedHeight > 0) {
        val margin = style.margin.top.coerceAtLeast(0.dp).roundToPx()
        val top = (style.padding.top.coerceAtLeast(0.dp) + (style.borderTop?.width ?: 0.dp)).roundToPx()
        val bottom = (style.padding.bottom.coerceAtLeast(0.dp) + (style.borderBottom?.width ?: 0.dp)).roundToPx()
        (expectedHeight - margin - top - bottom).coerceAtLeast(0).toDp()
    } else Dp.Unspecified
    when {
        !boxMaxHeight.isSpecified || boxMaxHeight == Dp.Infinity -> measured
        !measured.isSpecified -> boxMaxHeight
        else -> minOf(boxMaxHeight, measured)
    }
}
