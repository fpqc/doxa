// PaginatedReader.kt
@file:Suppress("VariableNeverRead")

package io.github.fpqc.doxa.paginatedreader

import io.github.fpqc.doxa.epubreader.SourceLanding
import android.os.Build
import io.github.fpqc.doxa.epubreader.PaginatedJump
import io.github.fpqc.doxa.shared.reader.readerParagraphTypographyLayer
import io.github.fpqc.doxa.shared.toSharedReaderTextAlign
import androidx.compose.ui.unit.isSpecified
import androidx.annotation.RequiresApi
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.PopupPositionProvider
import androidx.core.net.toUri
import io.github.fpqc.doxa.epubreader.PageTexture
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.plainTextCharacterCount
import io.github.fpqc.doxa.epubreader.ReaderTextAlign
import io.github.fpqc.doxa.epubreader.UserHighlight
import io.github.fpqc.doxa.paginatedreader.data.BookCacheDatabase
import io.github.fpqc.doxa.shared.HighlightStyle
import io.github.fpqc.doxa.shared.ReaderBookReplacementPreferences
import io.github.fpqc.doxa.shared.ReaderLocator as SharedReaderLocator
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.protobuf.ProtoBuf
import timber.log.Timber
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import io.github.fpqc.doxa.shared.reader.SharedPlaybackFragment

/**
 * Scrolls only after the pager has adopted the paginator's latest total.
 *
 * A chapter-count correction grows [PagerState.pageCount] through a state
 * update, but the shift event is delivered synchronously. Calling
 * `scrollToPage` in that window clamps the new book page to the old count and
 * strands the reader on a page from an earlier chapter. Waiting for the count
 * (bounded, so an unrelated pager change cannot hang the collector) makes the
 * scroll land on the page that was resolved from the stable locator.
 */
private suspend fun PagerState.scrollToPageWhenReady(targetPage: Int, waitMs: Long = 500L) {
    val desired = targetPage.coerceAtLeast(0)
    if (pageCount <= desired) {
        withTimeoutOrNull(waitMs) {
            snapshotFlow { pageCount }.first { it > desired }
        }
    }
    val adoptedPageCount = pageCount
    if (adoptedPageCount == 0) return
    scrollToPage(desired.coerceIn(0, adoptedPageCount - 1))
}



private data class PageFormat(
    val fontSizeMultiplier: Float,
    val lineHeightMultiplier: Float,
    val paragraphGapMultiplier: Float,
    val imageSizeMultiplier: Float,
    val hideImages: Boolean = false,
    val horizontalMarginMultiplier: Float,
    val verticalMarginMultiplier: Float,
    val fontFamily: FontFamily,
    val fontWeight: Int,
    val letterSpacing: Float,
    val textAlign: ReaderTextAlign,
    val pageSpreadGutterDp: Float = EpubPageSpread.SpreadGutterDp.toFloat(),
    val bookReplacementPreferences: ReaderBookReplacementPreferences,
    val bookReplacementFileId: String?,
    val bookReplacementSignature: String,
)

private class PageReflow(initial: PageFormat, private var bounds: Constraints, private var spread: Boolean) {
    var format by mutableStateOf(initial)
        private set
    var anchor by mutableStateOf<Locator?>(null)
    var paginator: BookPaginator? = null

    private fun position(pager: PagerState, fallback: () -> Locator?): Locator? {
        val active = paginator
        val page = active?.spreads?.spreadToBookPage(pager.currentPage, active.totalPageCount, spread)
        return resolvePaginatedReconfigurationAnchor(
            currentPageLocator = page?.let { active.getLocatorForPage(it) },
            fallbackLocator = fallback(),
        )
    }

    // The outgoing spread determines the book page, even when a rotation changes both dimensions.
    fun resize(next: Constraints, paired: Boolean, pager: PagerState, fallback: () -> Locator?) {
        if (bounds == next && spread == paired) return
        anchor = position(pager, fallback) ?: anchor
        bounds = next
        spread = paired
    }

    @Composable
    fun Apply(requested: PageFormat, pager: PagerState, fallback: () -> Locator?) {
        val latestFallback by rememberUpdatedState(fallback)
        LaunchedEffect(requested, pager) {
            if (requested == format) return@LaunchedEffect
            delay(400L)
            anchor = position(pager, latestFallback) ?: anchor
            format = requested
        }
    }
}

@Composable
internal fun rememberReaderTextStyle(
    fontSizeMultiplier: Float,
    lineHeightMultiplier: Float,
    fontFamily: FontFamily,
    fontWeight: Int,
    letterSpacing: Float,
): TextStyle {
    val baseTextStyle = MaterialTheme.typography.bodyLarge
    return remember(
        baseTextStyle,
        fontSizeMultiplier,
        lineHeightMultiplier,
        fontFamily,
        fontWeight,
        letterSpacing
    ) {
        val adjustedFontSize = baseTextStyle.fontSize * fontSizeMultiplier
        val adjustedLineHeight = adjustedFontSize * nativeLineHeightMultiplier(lineHeightMultiplier)

        baseTextStyle.copy(
            color = Color.Unspecified,
            // The style a block inherits where the publication declares nothing:
            // declared values override it in the block's own CSS.
            fontSize = adjustedFontSize,
            lineHeight = adjustedLineHeight,
            fontFamily = fontFamily,
            fontWeight = fontWeight.takeIf { it > 0 }?.let(::FontWeight),
            lineBreak = LineBreak.Simple,
            letterSpacing = letterSpacing.em,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(
                alignment = LineHeightStyle.Alignment.Proportional,
                trim = LineHeightStyle.Trim.None
            )
        )
    }
}

internal data class ReaderPageSpace(val horizontal: Dp, val vertical: Dp, val text: Constraints)

internal fun readerPageSpace(
    bodyConstraints: Constraints, density: Density, horizontalMargin: Float, verticalMargin: Float,
    gutterDp: Float = 0f, paired: Boolean = false,
): ReaderPageSpace = with(density) {
    val width = if (paired) ((bodyConstraints.maxWidth - gutterDp.dp.roundToPx()) / 2).coerceAtLeast(1)
        else bodyConstraints.maxWidth
    val height = bodyConstraints.maxHeight
    val horizontal = (16.dp * horizontalMargin).roundToPx().coerceAtMost(((width - 96.dp.roundToPx()) / 2).coerceAtLeast(0))
    val vertical = (16.dp * verticalMargin).roundToPx().coerceAtMost(((height - 160.dp.roundToPx()) / 2).coerceAtLeast(0))
    ReaderPageSpace(horizontal.toDp(), vertical.toDp(), bodyConstraints.copy(
        minWidth = 0, minHeight = 0,
        maxWidth = (width - horizontal * 2).coerceAtLeast(1),
        maxHeight = (height - vertical * 2).coerceAtLeast(1),
    ))
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@OptIn(ExperimentalFoundationApi::class, ExperimentalSerializationApi::class, FlowPreview::class)
@Composable
private fun rememberPagePaginator(
    book: EpubBook,
    bookId: String?,
    isDarkTheme: Boolean,
    effectiveBg: Color,
    effectiveText: Color,
    isTwoPageSpread: Boolean,
    initialChapterIndexInBook: () -> Int?,
    textConstraints: Constraints,
    layoutTextStyle: TextStyle,
    reflow: PageReflow,
): BookPaginator {
    val format = reflow.format
    val anchorLocatorForReconfig = reflow.anchor
    val textMeasurer = rememberTextMeasurer()
    val resolver = androidx.compose.ui.platform.LocalFontFamilyResolver.current
    val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
    val typography = remember(format.textAlign, format.lineHeightMultiplier, format.paragraphGapMultiplier) {
        readerParagraphTypographyLayer(
            textAlign = format.textAlign.toSharedReaderTextAlign(),
            lineHeightMultiplier = format.lineHeightMultiplier,
            paragraphGapMultiplier = format.paragraphGapMultiplier
        )
    }

    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val fonts = rememberReaderBookFonts(book, bookId, textConstraints)
    val mathMLRenderer = remember { MathMLRenderer(context.applicationContext) }

    DisposableEffect(Unit) {
        onDispose {
            mathMLRenderer.destroy()
            Timber.d("PaginatedReaderScreen disposed, MathMLRenderer destroyed.")
        }
    }
    return remember(
        resolver, layoutDirection, density,
        book,
        bookId,
        textConstraints,
        isTwoPageSpread,
        format.pageSpreadGutterDp,
        layoutTextStyle,
        typography,
        format.lineHeightMultiplier,
        format.paragraphGapMultiplier,
        format.imageSizeMultiplier,
        format.hideImages,
        format.verticalMarginMultiplier,
        format.bookReplacementSignature,
        format.bookReplacementFileId
    ) {
        val bookCacheDao =
            BookCacheDatabase.getDatabase(context.applicationContext).bookCacheDao()
        val proto = ProtoBuf { serializersModule = semanticBlockModule }

        val uniqueBookId = bookId ?: if (book.fileName.length > 20) book.fileName else book.title

        val effectiveInitialChapter = anchorLocatorForReconfig?.chapterIndex ?: initialChapterIndexInBook() ?: 0
        Timber.d("Recreating BookPaginator for ID: $uniqueBookId. TextAlign: " + typography.textAlign)
        Timber.tag("ReflowPaginationDiag").d("PaginatedReaderScreen: Instantiating BookPaginator. book.chaptersForPagination.size=${book.chaptersForPagination.size}, initialChapter=$effectiveInitialChapter")

        BookPaginator(
            coroutineScope = coroutineScope,
            chapters = book.chaptersForPagination, sourceSpine = book.sourceSpine,
            textMeasurer = textMeasurer,
            chapterMeasurer = { androidx.compose.ui.text.TextMeasurer(resolver, density, layoutDirection) },
            constraints = textConstraints,
            textStyle = layoutTextStyle,
            extractionBasePath = book.extractionBasePath,
            density = density,
            fontFamilyMap = fonts.families,
            isDarkTheme = isDarkTheme,
            themeBackgroundColor = effectiveBg,
            themeTextColor = effectiveText,
            bookId = uniqueBookId,
            bookCacheDao = bookCacheDao,
            proto = proto,
            initialChapterToPaginate = effectiveInitialChapter, reflowTarget = anchorLocatorForReconfig,
            bookCss = book.css,
            userAgentStylesheet = UserAgentStylesheet.default, bookLanguage = book.language,
            allFontFaces = fonts.faces,
            context = context.applicationContext,
            mathMLRenderer = mathMLRenderer,
            typography = typography,
            imageSizeMultiplier = format.imageSizeMultiplier,
            hideImages = format.hideImages,
            verticalMarginMultiplier = format.verticalMarginMultiplier,
            bookReplacementPreferences = format.bookReplacementPreferences,
            bookReplacementFileId = format.bookReplacementFileId
        )
    }

}

private class PageLinkAnchor {
    var locator: Locator? = null
    var epoch = 0L
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@OptIn(ExperimentalFoundationApi::class, ExperimentalSerializationApi::class, FlowPreview::class)
@Composable
private fun PagePositionEffects(
    paginator: BookPaginator, pagerState: PagerState, isTwoPageSpread: Boolean,
    landing: SourceLanding, reflow: PageReflow, paginatedJump: PaginatedJump,
    link: PaginatedLinkRequest, local: PageLinkAnchor, isPagerInitialized: Boolean,
    fallbackLocatorForReconfiguration: () -> Locator? = { null },
    explicitNavigationAnchor: Locator? = null,
    explicitNavigationEpoch: Long = 0L,
    isExternalNavigationInProgress: Boolean = false,
) {
    val latestExternalNavigationAnchor by rememberUpdatedState(explicitNavigationAnchor)
    val latestExternalNavigationEpoch by rememberUpdatedState(explicitNavigationEpoch)
    val latestIsExternalNavigationInProgress by rememberUpdatedState(isExternalNavigationInProgress)
    val latestFallbackLocatorForReconfiguration by rememberUpdatedState(fallbackLocatorForReconfiguration)
    LaunchedEffect(paginator) {
        if (reflow.anchor != null) {
            Timber.tag("POS_DIAG").d("Restoration Triggered. Anchor Locator: $reflow.anchor")

            try {
                snapshotFlow { paginator.isLoading }.filter { !it }.first()

                val destination = landing.destination(
                    paginator.layoutSources, reflow.anchor
                ) ?: return@LaunchedEffect
                val targetLocator = destination.locator
                if (targetLocator != null) {
                    val page = paginator.readablePage(targetLocator, isTwoPageSpread)
                        ?: paginator.findStablePageForLocator(targetLocator)

                    Timber.tag("POS_DIAG").d("Restoration Result: Paginator resolved locator to page: $page")

                    if (page != null) {
                        val totalBookPages = paginator.totalPageCount
                        val spread = paginator.spreads.bookPageToSpread(page, totalBookPages, isTwoPageSpread)
                        Timber.tag(EpubSpreadBlinkTag).d(
                            "restore book=$page spread=$spread totalBook=$totalBookPages twoPage=$isTwoPageSpread"
                        )
                        pagerState.scrollToPage(spread)
                        paginator.onUserScrolledTo(page)
                        val head = paginator.spreads.spreadToBookPage(spread, totalBookPages, isTwoPageSpread)
                        destination.complete(paginator.getLocatorForPage(head))
                        Timber.tag("POS_DIAG").i("Restoration: Pager scrolled to $spread (book page $page)")
                    } else {
                        val startPage = paginator.chapterStartPageIndices[targetLocator.chapterIndex]
                        if (startPage != null) {
                            Timber.tag("POS_DIAG").w("Restoration: Precise page not found, falling back to chapter start: $startPage")
                            val totalBookPages = paginator.totalPageCount
                            pagerState.scrollToPage(paginator.spreads.bookPageToSpread(startPage, totalBookPages, isTwoPageSpread))
                            paginator.onUserScrolledTo(startPage)
                            destination.complete()
                        }
                    }
                }
            } finally {
                if (reflow.paginator === paginator) reflow.anchor = null
            }
        }
    }

    // The retained viewport owns the drag. PagerState only starts scrolling
    // on release. Keep low-priority layout and prefix renumbering off both.
    val dragging = paginatedJump.contentDrags.collectIsDraggedAsState()
    val restoringPage by rememberUpdatedState(!isPagerInitialized || reflow.anchor != null)
    LaunchedEffect(paginator, pagerState, dragging) {
        snapshotFlow { pagerState.isScrollInProgress || dragging.value }
            .collect { paginator.browsing.value = it }
    }
    LaunchedEffect(paginator, pagerState, dragging) {
        snapshotFlow {
            if (!restoringPage && canRenumberSpreads(
                    dragging.value, pagerState.isScrollInProgress, pagerState.currentPageOffsetFraction,
                    paginator.preparingPageCounts, pagerState.currentPage
                )
            ) paginator.spreads.origin else 0
        }.collect { origin ->
            if (origin != 0 && !(origin == -1 && isTwoPageSpread)) {
                val target = paginator.spreads.settle(pagerState.currentPage, isTwoPageSpread)
                pagerState.requestScrollToPage(target)
            }
        }
    }

    LaunchedEffect(pagerState, paginator) {
        snapshotFlow { pagerState.currentPage }.debounce(500)
            .collectLatest { spread ->
                if (!restoringPage) {
                    val totalBookPages = paginator.totalPageCount
                    paginator.onUserScrolledTo(
                        paginator.spreads.spreadToBookPage(spread, totalBookPages, isTwoPageSpread)
                    )
                }
            }
    }

    LaunchedEffect(paginator, pagerState) {
        paginator.pageShiftRequest.collect { shiftAmount ->
            if (restoringPage || paginator.spreads.active) return@collect
            if (pagerState.pageCount <= 0) {
                Timber.tag(READER_UI_STABLE_PAGE_NAV_TAG)
                    .w("shift_drop reason=emptyPager shift=$shiftAmount")
                return@collect
            }

            val bookPaginator = paginator
            val currentSpreadBeforeShift = pagerState.currentPage
            val totalBookPagesForShift = bookPaginator.totalPageCount
            val currentPageBeforeShift = paginator.spreads.spreadToBookPage(
                currentSpreadBeforeShift, totalBookPagesForShift, isTwoPageSpread
            )
            val now = System.currentTimeMillis()
            val externalAgeMs = if (latestExternalNavigationEpoch > 0L) {
                now - latestExternalNavigationEpoch
            } else {
                -1L
            }
            val localAgeMs = if (local.epoch > 0L) {
                now - local.epoch
            } else {
                -1L
            }
            val recentExternalNavigation =
                externalAgeMs in 0L..EXPLICIT_NAVIGATION_SHIFT_ANCHOR_WINDOW_MS
            val recentLocalNavigation =
                localAgeMs in 0L..EXPLICIT_NAVIGATION_SHIFT_ANCHOR_WINDOW_MS
            val activeExplicitAnchor = when {
                latestIsExternalNavigationInProgress -> latestExternalNavigationAnchor
                link.resolving -> local.locator
                else -> null
            }
            val recentExplicitAnchor = when {
                recentExternalNavigation -> latestExternalNavigationAnchor
                recentLocalNavigation -> local.locator
                else -> null
            }
            val activeExplicitAnchorSource = when {
                activeExplicitAnchor == null -> null
                latestIsExternalNavigationInProgress -> "explicit_external_active"
                else -> "explicit_link"
            }
            val recentExplicitAnchorSource = when {
                recentExplicitAnchor == null -> null
                recentExternalNavigation -> "explicit_external_recent"
                else -> "explicit_link_recent"
            }
            val currentPageLocator = bookPaginator.getLocatorForPage(currentPageBeforeShift)
            val fallbackLocator = latestFallbackLocatorForReconfiguration()
            var anchorSource = "none"
            val anchor = when {
                reflow.anchor != null -> {
                    anchorSource = "reconfiguration"
                    reflow.anchor
                }
                activeExplicitAnchor != null -> {
                    anchorSource = activeExplicitAnchorSource ?: "explicit_active"
                    activeExplicitAnchor
                }
                fallbackLocator != null -> {
                    anchorSource = "last_known"
                    fallbackLocator
                }
                recentExplicitAnchor != null -> {
                    anchorSource = recentExplicitAnchorSource ?: "explicit_recent"
                    recentExplicitAnchor
                }
                currentPageLocator != null -> {
                    anchorSource = "current_page"
                    currentPageLocator
                }
                else -> null
            }

            Timber.tag(READER_UI_STABLE_PAGE_NAV_TAG).d(
                "shift_received shift=$shiftAmount currentPage=$currentPageBeforeShift anchorSource=$anchorSource anchor=$anchor currentLocator=$currentPageLocator fallback=$fallbackLocator externalInProgress=$latestIsExternalNavigationInProgress linkInProgress=${link.resolving} externalAgeMs=$externalAgeMs localAgeMs=$localAgeMs"
            )

            val resolvedPage = anchor?.let { locator ->
                bookPaginator.findStablePageForLocator(locator)
            }

            if (resolvedPage != null) {
                Timber.tag(READER_UI_STABLE_PAGE_NAV_TAG).d(
                    "shift_apply_stable shift=$shiftAmount from=$currentPageBeforeShift to=$resolvedPage anchorSource=$anchorSource anchor=$anchor"
                )
                val totalBookPages = bookPaginator.totalPageCount
                val targetSpread = paginator.spreads.bookPageToSpread(
                    resolvedPage, totalBookPages, isTwoPageSpread
                )
                val pageCountBeforeScroll = pagerState.pageCount
                pagerState.scrollToPageWhenReady(targetSpread)
                Timber.tag(READER_UI_STABLE_PAGE_NAV_TAG).d(
                    "shift_scroll_complete target=$targetSpread current=${pagerState.currentPage} " +
                        "pageCountBefore=$pageCountBeforeScroll pageCountAfter=${pagerState.pageCount}"
                )
                paginator.onUserScrolledTo(resolvedPage)
            } else {
                val maxPage = (pagerState.pageCount - 1).coerceAtLeast(0)
                val totalBookPages = bookPaginator.totalPageCount
                val shiftedBookPage = (currentPageBeforeShift + shiftAmount)
                    .coerceIn(0, (totalBookPages - 1).coerceAtLeast(0))
                val newPage = paginator.spreads.bookPageToSpread(shiftedBookPage, totalBookPages, isTwoPageSpread)
                    .coerceIn(0, maxPage)
                Timber.tag(READER_UI_STABLE_PAGE_NAV_TAG).w(
                    "shift_apply_relative shift=$shiftAmount from=$currentPageBeforeShift to=$newPage anchorSource=$anchorSource anchor=$anchor"
                )
                pagerState.scrollToPageWhenReady(newPage)
                paginator.onUserScrolledTo(shiftedBookPage)
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@OptIn(ExperimentalFoundationApi::class, ExperimentalSerializationApi::class, FlowPreview::class)
@Composable
internal fun PaginatedReaderScreen(
    landing: SourceLanding,
    isPagerInitialized: Boolean,
    modifier: Modifier = Modifier,
    book: EpubBook,
    bookId: String? = null,
    isDarkTheme: Boolean,
    effectiveBg: Color,
    effectiveText: Color,
    pagerState: PagerState,
    isPageTurnAnimationEnabled: Boolean,
    paginatedJump: PaginatedJump,
    captureOverviewPage: @Composable (Int) -> Modifier = { Modifier },
    readout: SpreadReadout = SpreadReadout(),
    bookmarkCorner: @Composable (Int) -> Unit = {},
    onOverviewPageSelected: ((Int) -> Unit)? = null,
    overviewAnimationMillis: Int = 220,
    isRightToLeftPagination: Boolean = false,
    isTwoPageSpread: Boolean = false,
    pageSpreadGutterDp: Float = EpubPageSpread.SpreadGutterDp.toFloat(),
    searchMark: EpubSearchMark?,
    fontSizeMultiplier: Float,
    lineHeightMultiplier: Float,
    paragraphGapMultiplier: Float,
    imageSizeMultiplier: Float,
    hideImages: Boolean = false,
    horizontalMarginMultiplier: Float,
    verticalMarginMultiplier: Float,
    fontFamily: FontFamily,
    fontWeight: Int,
    letterSpacing: Float,
    textAlign: ReaderTextAlign,
    bookReplacementPreferences: ReaderBookReplacementPreferences = ReaderBookReplacementPreferences(),
    bookReplacementFileId: String? = bookId,
    ttsHighlightInfo: SharedPlaybackFragment?,
    wordAtPlayback: ((SharedPlaybackFragment) -> SharedPlaybackFragment)?,
    speechChapter: Int? = null,
    initialChapterIndexInBook: () -> Int?,
    fallbackLocatorForReconfiguration: () -> Locator? = { null },
    explicitNavigationAnchor: Locator? = null,
    explicitNavigationEpoch: Long = 0L,
    isExternalNavigationInProgress: Boolean = false,
    onReconfigurationAnchorCaptured: (Locator) -> Unit = {},
    onReconfigurationRestoreActiveChanged: (Boolean) -> Unit = {},
    onPaginatorReady: (IPaginator) -> Unit,
    onTap: (Offset?) -> Unit,
    onWordSelectedForAiDefinition: (String) -> Unit,
    onTranslate: (String) -> Unit,
    onSearch: (String) -> Unit,
    onSyncToChunk: ((String, Int, Int) -> Unit)? = null,
    onStartTtsFromSelection: (String, Int) -> Unit,
    onNoteRequested: (UserHighlight?) -> Unit,
    onFootnoteRequested: (String) -> Unit,
    onInternalLinkNavigated: (Int, Locator?) -> Unit = { _, _ -> },
    userHighlights: List<UserHighlight>,
    onHighlightCreated: (String, String, String, SharedReaderLocator, HighlightStyle) -> Unit,
    onHighlightRecolored: (highlightId: String, colorArgb: Int, style: HighlightStyle) -> Unit,
    onHighlightDeleted: (String) -> Unit,
    /**
     * The reader-wide chapter indexes highlights are placed against, built and repaired by the reader
     * rather than by each surface, so switching reading modes reuses one answer.
     */
    chapterHighlightIndexes: ChapterHighlightIndexes,
    activeHighlightPalette: List<Int>,
    onOpenPaletteManager: () -> Unit,
    texture: PageTexture? = null
) {
    val local = remember { PageLinkAnchor() }
    val bookReplacementSignature = remember(bookReplacementPreferences, bookReplacementFileId) {
        bookReplacementPreferences.signatureForFile(bookReplacementFileId)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize().background(effectiveBg)) {
        val bodyConstraints = readout.bodyConstraints(this.constraints, LocalDensity.current)
        val requested = PageFormat(
            fontSizeMultiplier, lineHeightMultiplier, paragraphGapMultiplier, imageSizeMultiplier,
            hideImages, horizontalMarginMultiplier, verticalMarginMultiplier, fontFamily, fontWeight,
            letterSpacing, textAlign, pageSpreadGutterDp, bookReplacementPreferences,
            bookReplacementFileId, bookReplacementSignature,
        )
        val reflow = remember(bookId) { PageReflow(requested, bodyConstraints, isTwoPageSpread) }
        reflow.resize(bodyConstraints, isTwoPageSpread, pagerState, fallbackLocatorForReconfiguration)
        reflow.Apply(requested, pagerState, fallbackLocatorForReconfiguration)
        val format = reflow.format
        val layoutTextStyle = rememberReaderTextStyle(
            format.fontSizeMultiplier, format.lineHeightMultiplier, format.fontFamily,
            format.fontWeight, format.letterSpacing,
        )
        val textStyle = remember(layoutTextStyle, effectiveText) {
            layoutTextStyle.copy(color = effectiveText)
        }

        val density = LocalDensity.current
        val (horizontalPadding, verticalPadding, textConstraints) = remember(bodyConstraints, density, format, isTwoPageSpread) {
            readerPageSpace(bodyConstraints, density, format.horizontalMarginMultiplier,
                format.verticalMarginMultiplier, format.pageSpreadGutterDp, isTwoPageSpread)
        }
        val coroutineScope = rememberCoroutineScope()
        val anchorLocatorForReconfig = reflow.anchor
        // Scope the shield to the pending anchor. A cancelled worker from the
        // previous layout must never drop the shield on its replacement.
        if (anchorLocatorForReconfig != null) {
            DisposableEffect(Unit) {
                onReconfigurationRestoreActiveChanged(true)
                onDispose { onReconfigurationRestoreActiveChanged(false) }
            }
            LaunchedEffect(anchorLocatorForReconfig) {
                anchorLocatorForReconfig?.let(onReconfigurationAnchorCaptured)
            }
        }

        val paginator = rememberPagePaginator(
            book, bookId, isDarkTheme, effectiveBg, effectiveText, isTwoPageSpread, initialChapterIndexInBook,
            textConstraints, layoutTextStyle, reflow,
        )
        LaunchedEffect(paginator) {
            onPaginatorReady(paginator)
            reflow.paginator = paginator
        }

        val link = remember(paginator) { PaginatedLinkRequest(coroutineScope) }
        DisposableEffect(paginator) {
            onDispose {
                link.dispose()
                if (reflow.paginator === paginator) {
                    reflow.paginator = null
                }
                paginator.dispose()
            }
        }

        PagePositionEffects(
            paginator, pagerState, isTwoPageSpread, landing, reflow, paginatedJump, link, local,
            isPagerInitialized, fallbackLocatorForReconfiguration, explicitNavigationAnchor,
            explicitNavigationEpoch, isExternalNavigationInProgress,
        )

        if (io.github.fpqc.doxa.BuildConfig.DEBUG) {
            RenderComparison.run(paginator, pagerState, paginatedJump,
                if (isPageTurnAnimationEnabled && overviewAnimationMillis > 0) 400 else 0)
        }
        PaginatedReaderContent(
            uiState = PaginatedReaderUiState(paginator), spreads = paginator.spreads,
            pagerState = pagerState,
            isPageTurnAnimationEnabled = isPageTurnAnimationEnabled && onOverviewPageSelected == null,
            residentTurnAnimation = isPageTurnAnimationEnabled,
            paginatedJump = paginatedJump,
            captureOverviewPage = captureOverviewPage,
            readout = readout,
            bookmarkCorner = bookmarkCorner,
            onOverviewPageSelected = onOverviewPageSelected,
            overviewAnimationMillis = overviewAnimationMillis,
            isRightToLeftPagination = isRightToLeftPagination,
            isTwoPageSpread = isTwoPageSpread,
            spreadGutterDp = format.pageSpreadGutterDp,
            effectiveBg = effectiveBg,
            selectedMark = searchMark,
            playbackFragment = ttsHighlightInfo,
            wordAtPlayback = wordAtPlayback,
            speechChapter = speechChapter,
            textStyle = textStyle,
            imageSizeMultiplier = format.imageSizeMultiplier,
            hideImages = format.hideImages,
            horizontalPadding = horizontalPadding,
            verticalPadding = verticalPadding,
            onGetCachedPage = remember(paginator) { paginator::cachedPage },
            onGetPage = { page, prefetch -> paginator.getPageContent(page, prefetch) },
            onGetChapterIndex = { pageIndex -> paginator.findChapterIndexForPage(pageIndex) },
            onGetChapterPath = { pageIndex -> paginator.getChapterPathForPage(pageIndex) },
            onGetChapterInfo = { pageIndex ->
                paginator.findChapterIndexForPage(pageIndex)?.let { chapterIndex ->
                    val chapter = book.chaptersForPagination.getOrNull(chapterIndex)
                    val estimatedPages = paginator.chapterPageCounts[chapterIndex]
                    if (chapter != null) {
                        Pair(chapter.title, estimatedPages)
                    } else {
                        null
                    }
                }
            },
            onInternalLinkNavigated = onInternalLinkNavigated,
            onLinkClick = { currentChapterPath, href, onNavComplete ->
                link.start(
                    readFootnote = {
                        Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                            "nav_request currentChapterPath=${currentChapterPath.readerLinkDiagPreview()} href=${href.readerLinkDiagPreview()}"
                        )
                        resolveReaderFootnoteHtml(book, currentChapterPath, href)
                    },
                    resolvePage = {
                        Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                            "nav_resolve_start currentChapterPath=${currentChapterPath.readerLinkDiagPreview()} " +
                                "href=${href.readerLinkDiagPreview()}"
                        )
                        paginator.findStablePageForHref(currentChapterPath, href)
                    },
                    showFootnote = { footnoteHtml ->
                        Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                            "nav_footnote_open href=${href.readerLinkDiagPreview()} htmlChars=$footnoteHtml.length"
                        )
                        onFootnoteRequested(footnoteHtml)
                    },
                    navigate = { targetPage ->
                        if (targetPage != null) {
                            val targetAnchor = paginator.getLocatorForPage(targetPage)
                            val navigationEpoch = System.currentTimeMillis()
                            local.locator = targetAnchor
                            local.epoch = navigationEpoch
                            Timber.tag(READER_UI_STABLE_PAGE_NAV_TAG).d(
                                "link_resolved href=$href targetPage=$targetPage anchor=$targetAnchor epoch=$navigationEpoch"
                            )
                            Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                                "nav_resolve_success href=${href.readerLinkDiagPreview()} targetPage=$targetPage " +
                                    "targetAnchor=$targetAnchor"
                            )
                            paginator.onUserScrolledTo(targetPage)
                            onNavComplete(targetPage)
                        } else {
                            Timber.tag(READER_UI_STABLE_PAGE_NAV_TAG).w(
                                "link_failed href=$href currentChapterPath=$currentChapterPath"
                            )
                            Timber.tag(TAG_PAGINATED_LINK_DIAG).w(
                                "nav_resolve_failed currentChapterPath=${currentChapterPath.readerLinkDiagPreview()} " +
                                    "href=${href.readerLinkDiagPreview()}"
                            )
                        }
                    },
                )
            },
            onTap = onTap,
            onWordSelectedForAiDefinition = onWordSelectedForAiDefinition,
            onTranslate = onTranslate,
            onSearch = onSearch,
            onSyncToChunk = onSyncToChunk,
            onStartTtsFromSelection = onStartTtsFromSelection,
            onNoteRequested = onNoteRequested,
            userHighlights = userHighlights,
            onHighlightCreated = onHighlightCreated,
            onHighlightRecolored = onHighlightRecolored,
            onHighlightDeleted = onHighlightDeleted,
            chapterHighlightIndexes = chapterHighlightIndexes,
            isDarkTheme = isDarkTheme,
            activeHighlightPalette = activeHighlightPalette,
            onOpenPaletteManager = onOpenPaletteManager,
            effectiveText = effectiveText,
            pageTextureModifier = if (isPageTurnAnimationEnabled && onOverviewPageSelected == null) Modifier else texture?.modifier ?: Modifier,
            pageTextureBitmap = texture?.bitmap,
            pageTextureAlpha = texture?.alpha ?: 0f
        )

        androidx.compose.animation.AnimatedVisibility(
            visible = link.resolving,
            enter = androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.7f))
                    .clickable(enabled = true) { },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "Navigating...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        }
    }
}
