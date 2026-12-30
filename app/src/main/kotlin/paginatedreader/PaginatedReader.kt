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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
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
import io.github.fpqc.doxa.loadReaderTextureBitmap
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.plainTextCharacterCount
import io.github.fpqc.doxa.epubreader.ReaderTextAlign
import io.github.fpqc.doxa.epubreader.UserHighlight
import io.github.fpqc.doxa.paginatedreader.data.BookCacheDatabase
import io.github.fpqc.doxa.shared.HighlightStyle
import io.github.fpqc.doxa.shared.ReaderBookReplacementPreferences
import io.github.fpqc.doxa.shared.ReaderLocator as SharedReaderLocator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    isProUser: Boolean,
    isOss: Boolean = false,
    onShowDictionaryUpsellDialog: () -> Unit,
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
    activeTextureId: String? = null,
    activeTextureAlpha: Float = 0.55f
) {
    LaunchedEffect(userHighlights) {
        Timber.d("PaginatedReaderScreen: Received ${userHighlights.size} highlights.")
        userHighlights.forEach {
            Timber.d(" -> Received Highlight: CFI=${it.cfi}, Text='${it.text.take(20)}...'")
        }
    }

    val context = LocalContext.current
    val textureBitmap = remember(activeTextureId) {
        loadReaderTextureBitmap(context, activeTextureId)
    }

    val textureModifier = if (textureBitmap != null) {
        Modifier.drawBehind {
            val brush = ShaderBrush(
                ImageShader(textureBitmap, TileMode.Repeated, TileMode.Repeated)
            )
            drawRect(brush = brush, blendMode = BlendMode.SrcOver, alpha = activeTextureAlpha.coerceIn(0f, 1f))
        }
    } else Modifier

    var isNavigatingByLink by remember { mutableStateOf(false) }
    var localExplicitNavigationAnchor by remember { mutableStateOf<Locator?>(null) }
    var localExplicitNavigationEpoch by remember { mutableLongStateOf(0L) }
    val latestExternalNavigationAnchor by rememberUpdatedState(explicitNavigationAnchor)
    val latestExternalNavigationEpoch by rememberUpdatedState(explicitNavigationEpoch)
    val latestIsExternalNavigationInProgress by rememberUpdatedState(isExternalNavigationInProgress)
    val bookReplacementSignature = remember(bookReplacementPreferences, bookReplacementFileId) {
        bookReplacementPreferences.signatureForFile(bookReplacementFileId)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize().background(effectiveBg)) {
        val textMeasurer = rememberTextMeasurer()
        val resolver = androidx.compose.ui.platform.LocalFontFamilyResolver.current
        val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
        val baseTextStyle = MaterialTheme.typography.bodyLarge

        var debouncedFontSizeMult by remember { mutableFloatStateOf(fontSizeMultiplier) }
        var debouncedLineHeightMult by remember { mutableFloatStateOf(lineHeightMultiplier) }
        var debouncedParagraphGapMult by remember { mutableFloatStateOf(paragraphGapMultiplier) }
        var debouncedImageSizeMult by remember { mutableFloatStateOf(imageSizeMultiplier) }
        var debouncedHideImages by remember { mutableStateOf(hideImages) }
        var debouncedHorizontalMarginMult by remember { mutableFloatStateOf(horizontalMarginMultiplier) }
        var debouncedVerticalMarginMult by remember { mutableFloatStateOf(verticalMarginMultiplier) }
        var debouncedGutterDp by remember { mutableFloatStateOf(pageSpreadGutterDp) }
        var debouncedFontFamily by remember { mutableStateOf(fontFamily) }
        var debouncedFontWeight by remember { mutableIntStateOf(fontWeight) }
        var debouncedLetterSpacing by remember { mutableFloatStateOf(letterSpacing) }
        var debouncedTextAlign by remember { mutableStateOf(textAlign) }
        var debouncedBookReplacementSignature by remember { mutableStateOf(bookReplacementSignature) }
        var debouncedBookReplacementPreferences by remember { mutableStateOf(bookReplacementPreferences) }
        var debouncedBookReplacementFileId by remember { mutableStateOf(bookReplacementFileId) }

        var anchorLocatorForReconfig by remember { mutableStateOf<Locator?>(null) }
        val currentPaginatorRef = remember { mutableStateOf<IPaginator?>(null) }
        val latestFallbackLocatorForReconfiguration by rememberUpdatedState(fallbackLocatorForReconfiguration)

        val bodyConstraints = readout.bodyConstraints(this.constraints, LocalDensity.current)
        var previousConstraints by remember {
            mutableStateOf(bodyConstraints)
        }

        if (previousConstraints != bodyConstraints) {
            val activePaginator = currentPaginatorRef.value
            val currentPage = pagerState.currentPage
            val totalBookPages = (activePaginator as? BookPaginator)?.totalPageCount ?: 0
            val bookPage = (activePaginator as? BookPaginator)?.spreads?.spreadToBookPage(currentPage, totalBookPages, isTwoPageSpread) ?: currentPage
            val locator = resolvePaginatedReconfigurationAnchor(
                currentPageLocator = (activePaginator as? BookPaginator)?.getLocatorForPage(bookPage),
                fallbackLocator = fallbackLocatorForReconfiguration()
            )
            anchorLocatorForReconfig = locator

            Timber.tag("ThemeReconfig").d("""
            RECONFIG DETECTED
            - Reason: Constraints
            - Current Page: $currentPage
            - Saved Locator: $locator
        """.trimIndent())
            previousConstraints = bodyConstraints
        }

        // Two-page split view toggle: the pager speaks spreads while the
        // paginator speaks book pages, so capture a book-page locator with the
        // outgoing mapping before the halved-constraints paginator below
        // recreates. The restoration effect then re-seats the pager on the
        // spread containing the same content.
        var previousTwoPageSpread by remember { mutableStateOf(isTwoPageSpread) }
        if (previousTwoPageSpread != isTwoPageSpread) {
            val activePaginator = currentPaginatorRef.value
            val oldSpread = pagerState.currentPage
            val totalBookPages = (activePaginator as? BookPaginator)?.totalPageCount ?: 0
            val bookPage = (activePaginator as? BookPaginator)?.spreads?.spreadToBookPage(oldSpread, totalBookPages, previousTwoPageSpread) ?: oldSpread
            val locator = resolvePaginatedReconfigurationAnchor(
                currentPageLocator = (activePaginator as? BookPaginator)?.getLocatorForPage(bookPage),
                fallbackLocator = fallbackLocatorForReconfiguration()
            )
            anchorLocatorForReconfig = locator

            Timber.tag("ThemeReconfig").d("""
            RECONFIG DETECTED
            - Reason: PageSpread
            - Old spread: $oldSpread
            - Book page: $bookPage
            - Saved Locator: $locator
        """.trimIndent())
            previousTwoPageSpread = isTwoPageSpread
        }

        val layoutTextStyle = remember(
            baseTextStyle,
            debouncedFontSizeMult,
            debouncedLineHeightMult,
            debouncedFontFamily,
            debouncedFontWeight,
            debouncedLetterSpacing
        ) {
            val adjustedFontSize = baseTextStyle.fontSize * debouncedFontSizeMult
            val adjustedLineHeight = adjustedFontSize * nativeLineHeightMultiplier(debouncedLineHeightMult)

            baseTextStyle.copy(
                color = Color.Unspecified,
                // The style a block inherits where the publication declares nothing:
                // declared values override it in the block's own CSS.
                fontSize = adjustedFontSize,
                lineHeight = adjustedLineHeight,
                fontFamily = debouncedFontFamily,
                fontWeight = debouncedFontWeight.takeIf { it > 0 }?.let(::FontWeight),
                lineBreak = LineBreak.Simple,
                letterSpacing = debouncedLetterSpacing.em,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Proportional,
                    trim = LineHeightStyle.Trim.None
                )
            )
        }
        val textStyle = remember(layoutTextStyle, effectiveText) {
            layoutTextStyle.copy(color = effectiveText)
        }

        if (DEBUG_PAGE_TURN_DIAG) {
            LaunchedEffect(pagerState) {
                snapshotFlow { pagerState.currentPage }.collect { page ->
                    Timber.tag("PageTurnDiag").i("Pager Settled: Now on page $page at ${System.currentTimeMillis()}")
                }
            }

            LaunchedEffect(pagerState) {
                snapshotFlow { pagerState.isScrollInProgress }.collect { isScrolling ->
                    Timber.tag("PageTurnDiag").d("Pager Scroll State: isScrolling=$isScrolling")
                }
            }
        }

        LaunchedEffect(fontSizeMultiplier, lineHeightMultiplier, paragraphGapMultiplier, imageSizeMultiplier, hideImages, horizontalMarginMultiplier, verticalMarginMultiplier, pageSpreadGutterDp, fontFamily, fontWeight, letterSpacing, textAlign, bookReplacementSignature, bookReplacementFileId) {
            if (fontSizeMultiplier != debouncedFontSizeMult ||
                lineHeightMultiplier != debouncedLineHeightMult ||
                paragraphGapMultiplier != debouncedParagraphGapMult ||
                imageSizeMultiplier != debouncedImageSizeMult ||
                hideImages != debouncedHideImages ||
                horizontalMarginMultiplier != debouncedHorizontalMarginMult ||
                verticalMarginMultiplier != debouncedVerticalMarginMult ||
                pageSpreadGutterDp != debouncedGutterDp ||
                fontFamily != debouncedFontFamily ||
                fontWeight != debouncedFontWeight ||
                letterSpacing != debouncedLetterSpacing ||
                textAlign != debouncedTextAlign ||
                bookReplacementSignature != debouncedBookReplacementSignature ||
                bookReplacementFileId != debouncedBookReplacementFileId
            ) {
                Timber.d("Formatting changed. Waiting for debounce.")
                delay(400L)

                val activePaginator = currentPaginatorRef.value
                val currentPage = pagerState.currentPage
                val totalBookPages = (activePaginator as? BookPaginator)?.totalPageCount ?: 0
                val bookPage = (activePaginator as? BookPaginator)?.spreads?.spreadToBookPage(currentPage, totalBookPages, isTwoPageSpread) ?: currentPage
                val locator = resolvePaginatedReconfigurationAnchor(
                    currentPageLocator = (activePaginator as? BookPaginator)?.getLocatorForPage(bookPage),
                    fallbackLocator = fallbackLocatorForReconfiguration()
                )
                if (locator != null) {
                    anchorLocatorForReconfig = locator
                }

                debouncedFontSizeMult = fontSizeMultiplier
                debouncedLineHeightMult = lineHeightMultiplier
                debouncedParagraphGapMult = paragraphGapMultiplier
                debouncedImageSizeMult = imageSizeMultiplier
                debouncedHideImages = hideImages
                debouncedHorizontalMarginMult = horizontalMarginMultiplier
                debouncedVerticalMarginMult = verticalMarginMultiplier
                debouncedGutterDp = pageSpreadGutterDp
                debouncedFontFamily = fontFamily
                debouncedFontWeight = fontWeight
                debouncedLetterSpacing = letterSpacing
                debouncedTextAlign = textAlign
                debouncedBookReplacementSignature = bookReplacementSignature
                debouncedBookReplacementPreferences = bookReplacementPreferences
                debouncedBookReplacementFileId = bookReplacementFileId
                Timber.d("Debounce complete. Applying new format settings.")
            }
        }

        val typography = remember(debouncedTextAlign, debouncedLineHeightMult, debouncedParagraphGapMult) {
            readerParagraphTypographyLayer(
                textAlign = debouncedTextAlign.toSharedReaderTextAlign(),
                lineHeightMultiplier = debouncedLineHeightMult,
                paragraphGapMultiplier = debouncedParagraphGapMult
            )
        }

        val density = LocalDensity.current
        val requestedHorizontalPadding = 16.dp * debouncedHorizontalMarginMult
        val requestedVerticalPadding = 16.dp * debouncedVerticalMarginMult
        // Two-page split view: each book page is laid out in half the viewport
        // (minus the inter-page gutter), matching the shared measured paginator
        // geometry. This repaginates (more, narrower pages) via textConstraints.
        val spreadGutterPx = with(density) { debouncedGutterDp.dp.roundToPx() }
        val pageSlotMaxWidthPx = if (isTwoPageSpread) {
            ((bodyConstraints.maxWidth - spreadGutterPx) / 2).coerceAtLeast(1)
        } else {
            bodyConstraints.maxWidth
        }
        val effectiveReaderPadding =
            remember(bodyConstraints, density, requestedHorizontalPadding, requestedVerticalPadding, pageSlotMaxWidthPx) {
                val requestedHorizontalPaddingPx = with(density) { requestedHorizontalPadding.roundToPx() }
                val requestedVerticalPaddingPx = with(density) { requestedVerticalPadding.roundToPx() }
                val minReadableWidthPx = with(density) { 96.dp.roundToPx() }
                    .coerceAtMost(pageSlotMaxWidthPx)
                val minReadableHeightPx = with(density) { 160.dp.roundToPx() }
                    .coerceAtMost(bodyConstraints.maxHeight)
                val horizontalPaddingPx = requestedHorizontalPaddingPx.coerceAtMost(
                    ((pageSlotMaxWidthPx - minReadableWidthPx) / 2).coerceAtLeast(0)
                )
                val verticalPaddingPx = requestedVerticalPaddingPx.coerceAtMost(
                    ((bodyConstraints.maxHeight - minReadableHeightPx) / 2).coerceAtLeast(0)
                )
                with(density) {
                    horizontalPaddingPx.toDp() to verticalPaddingPx.toDp()
                }
            }
        val horizontalPadding = effectiveReaderPadding.first
        val verticalPadding = effectiveReaderPadding.second

        val textConstraints =
            remember(bodyConstraints, density, horizontalPadding, verticalPadding, pageSlotMaxWidthPx) {
                val horizontalPaddingPx = with(density) { horizontalPadding.roundToPx() }
                val verticalPaddingPx = with(density) { verticalPadding.roundToPx() }
                val finalConstraints = bodyConstraints.copy(
                    minWidth = 0,
                    maxWidth = (pageSlotMaxWidthPx - (2 * horizontalPaddingPx)).coerceAtLeast(1),
                    minHeight = 0,
                    maxHeight = (bodyConstraints.maxHeight - (2 * verticalPaddingPx)).coerceAtLeast(1)
                )
                finalConstraints
            }

        val coroutineScope = rememberCoroutineScope()
        val context = LocalContext.current
        val mathMLRenderer = remember { MathMLRenderer(context.applicationContext) }

        DisposableEffect(Unit) {
            onDispose {
                mathMLRenderer.destroy()
                Timber.d("PaginatedReaderScreen disposed, MathMLRenderer destroyed.")
            }
        }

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

        val paginator = remember(
            resolver, layoutDirection, density,
            book,
            bookId,
            textConstraints,
            isTwoPageSpread,
            debouncedGutterDp,
            layoutTextStyle,
            typography,
            debouncedLineHeightMult,
            debouncedParagraphGapMult,
            debouncedImageSizeMult,
            debouncedHideImages,
            debouncedVerticalMarginMult,
            debouncedBookReplacementSignature,
            debouncedBookReplacementFileId
        ) {
        val userAgentStylesheet = UserAgentStylesheet.default
            var allRules = OptimizedCssRules()
            val allFontFaces = mutableListOf<FontFaceInfo>()

            val uaResult = CssParser.parse(
                cssContent = userAgentStylesheet,
                cssPath = null,
                baseFontSizeSp = layoutTextStyle.fontSize.value,
                density = density.density,
                constraints = textConstraints,
                isDarkTheme = false,
                adaptThemeColors = false
            )
            allRules = allRules.merge(uaResult.rules)
            allFontFaces.addAll(uaResult.fontFaces)

            book.css.forEach { (path, content) ->
                val bookCssResult = CssParser.parse(
                    cssContent = content,
                    cssPath = path,
                    baseFontSizeSp = layoutTextStyle.fontSize.value,
                    density = density.density,
                    constraints = textConstraints,
                    isDarkTheme = false,
                    adaptThemeColors = false
                )
                allRules = allRules.merge(bookCssResult.rules)
                allFontFaces.addAll(bookCssResult.fontFaces)
            }
            val fontFamilyMap = loadFontFamilies(
                fontFaces = allFontFaces, extractionPath = book.extractionBasePath
            )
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
                fontFamilyMap = fontFamilyMap,
                isDarkTheme = isDarkTheme,
                themeBackgroundColor = effectiveBg,
                themeTextColor = effectiveText,
                bookId = uniqueBookId,
                bookCacheDao = bookCacheDao,
                proto = proto,
                initialChapterToPaginate = effectiveInitialChapter, reflowTarget = anchorLocatorForReconfig,
                bookCss = book.css,
                userAgentStylesheet = userAgentStylesheet, bookLanguage = book.language,
                allFontFaces = allFontFaces,
                context = context.applicationContext,
                mathMLRenderer = mathMLRenderer,
                typography = typography,
                imageSizeMultiplier = debouncedImageSizeMult,
                hideImages = debouncedHideImages,
                verticalMarginMultiplier = debouncedVerticalMarginMult,
                bookReplacementPreferences = debouncedBookReplacementPreferences,
                bookReplacementFileId = debouncedBookReplacementFileId
            )
        }

        LaunchedEffect(paginator) {
            onPaginatorReady(paginator)
            currentPaginatorRef.value = paginator
        }

        DisposableEffect(paginator) {
            onDispose {
                if (currentPaginatorRef.value === paginator) {
                    currentPaginatorRef.value = null
                }
                paginator.dispose()
            }
        }

        LaunchedEffect(paginator) {
            if (anchorLocatorForReconfig != null) {
                Timber.tag("POS_DIAG").d("Restoration Triggered. Anchor Locator: $anchorLocatorForReconfig")

                try {
                    snapshotFlow { paginator.isLoading }.filter { !it }.first()

                    val destination = landing.destination(
                        (paginator as? BookPaginator)?.layoutSources, anchorLocatorForReconfig
                    ) ?: return@LaunchedEffect
                    val targetLocator = destination.locator
                    if (targetLocator != null) {
                        val page = paginator.readablePage(targetLocator, isTwoPageSpread)
                            ?: paginator.findStablePageForLocator(targetLocator)

                        Timber.tag("POS_DIAG").d("Restoration Result: Paginator resolved locator to page: $page")

                        if (page != null) {
                            val totalBookPages = (paginator as? BookPaginator)?.totalPageCount ?: 0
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
                                val totalBookPages = (paginator as? BookPaginator)?.totalPageCount ?: 0
                                pagerState.scrollToPage(paginator.spreads.bookPageToSpread(startPage, totalBookPages, isTwoPageSpread))
                                paginator.onUserScrolledTo(startPage)
                                destination.complete()
                            }
                        }
                    }
                } finally {
                    if (currentPaginatorRef.value === paginator) anchorLocatorForReconfig = null
                }
            }
        }

        // The retained viewport owns the drag. PagerState only starts scrolling
        // on release. Keep low-priority layout and prefix renumbering off both.
        val dragging = paginatedJump.contentDrags.collectIsDraggedAsState()
        val restoringPage by rememberUpdatedState(!isPagerInitialized || anchorLocatorForReconfig != null)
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
                        val totalBookPages = (paginator as? BookPaginator)?.totalPageCount ?: 0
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

                val bookPaginator = paginator as? BookPaginator
                val currentSpreadBeforeShift = pagerState.currentPage
                val totalBookPagesForShift = bookPaginator?.totalPageCount ?: 0
                val currentPageBeforeShift = paginator.spreads.spreadToBookPage(
                    currentSpreadBeforeShift, totalBookPagesForShift, isTwoPageSpread
                )
                val now = System.currentTimeMillis()
                val externalAgeMs = if (latestExternalNavigationEpoch > 0L) {
                    now - latestExternalNavigationEpoch
                } else {
                    -1L
                }
                val localAgeMs = if (localExplicitNavigationEpoch > 0L) {
                    now - localExplicitNavigationEpoch
                } else {
                    -1L
                }
                val recentExternalNavigation =
                    externalAgeMs in 0L..EXPLICIT_NAVIGATION_SHIFT_ANCHOR_WINDOW_MS
                val recentLocalNavigation =
                    localAgeMs in 0L..EXPLICIT_NAVIGATION_SHIFT_ANCHOR_WINDOW_MS
                val activeExplicitAnchor = when {
                    latestIsExternalNavigationInProgress -> latestExternalNavigationAnchor
                    isNavigatingByLink -> localExplicitNavigationAnchor
                    else -> null
                }
                val recentExplicitAnchor = when {
                    recentExternalNavigation -> latestExternalNavigationAnchor
                    recentLocalNavigation -> localExplicitNavigationAnchor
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
                val currentPageLocator = bookPaginator?.getLocatorForPage(currentPageBeforeShift)
                val fallbackLocator = latestFallbackLocatorForReconfiguration()
                var anchorSource = "none"
                val anchor = when {
                    anchorLocatorForReconfig != null -> {
                        anchorSource = "reconfiguration"
                        anchorLocatorForReconfig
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
                    "shift_received shift=$shiftAmount currentPage=$currentPageBeforeShift anchorSource=$anchorSource anchor=$anchor currentLocator=$currentPageLocator fallback=$fallbackLocator externalInProgress=$latestIsExternalNavigationInProgress linkInProgress=$isNavigatingByLink externalAgeMs=$externalAgeMs localAgeMs=$localAgeMs"
                )

                val resolvedPage = anchor?.let { locator ->
                    bookPaginator?.findStablePageForLocator(locator)
                }

                if (resolvedPage != null) {
                    Timber.tag(READER_UI_STABLE_PAGE_NAV_TAG).d(
                        "shift_apply_stable shift=$shiftAmount from=$currentPageBeforeShift to=$resolvedPage anchorSource=$anchorSource anchor=$anchor"
                    )
                    val totalBookPages = bookPaginator?.totalPageCount ?: 0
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
                    val totalBookPages = bookPaginator?.totalPageCount ?: 0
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

        val uiState = PaginatedReaderUiState(
            // Read a single Compose snapshot. Mirroring each field through a
            // separate flow rendered the same correction again one frame later.
            isLoading = paginator.isLoading,
            totalPageCount = paginator.totalPageCount,
            generation = paginator.generation
        )

        if (io.github.fpqc.doxa.BuildConfig.DEBUG) {
            RenderComparison.run(paginator, pagerState, paginatedJump,
                if (isPageTurnAnimationEnabled && overviewAnimationMillis > 0) 400 else 0)
        }
        PaginatedReaderContent(
            uiState = uiState, spreads = paginator.spreads,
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
            totalBookPageCount = uiState.totalPageCount,
            spreadGutterDp = debouncedGutterDp,
            effectiveBg = effectiveBg,
            selectedMark = searchMark,
            playbackFragment = ttsHighlightInfo,
            wordAtPlayback = wordAtPlayback,
            speechChapter = speechChapter,
            textStyle = textStyle,
            imageSizeMultiplier = debouncedImageSizeMult,
            hideImages = debouncedHideImages,
            horizontalPadding = horizontalPadding,
            verticalPadding = verticalPadding,
            onGetCachedPage = remember(paginator) { paginator::cachedPage },
            onGetPage = { pageIndex, prefetchAdjacent ->
                val startTime = System.currentTimeMillis()
                val result = paginator.getPageContent(pageIndex, prefetchAdjacent)
                val duration = System.currentTimeMillis() - startTime
                if (DEBUG_PAGE_TURN_DIAG && duration > 16) {
                    Timber.tag("PageTurnDiag")
                        .w("HEAVY TASK: paginator.getPageContent($pageIndex) took ${duration}ms on Thread ${Thread.currentThread().name}")
                }
                result
            },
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
                coroutineScope.launch(Dispatchers.IO) {
                    Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                        "nav_request currentChapterPath=${currentChapterPath.readerLinkDiagPreview()} " +
                            "href=${href.readerLinkDiagPreview()}"
                    )
                    withContext(Dispatchers.Main) { isNavigatingByLink = true }
                    try {
                        val footnoteHtml = resolveReaderFootnoteHtml(book, currentChapterPath, href)
                        if (!footnoteHtml.isNullOrBlank()) {
                            Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                                "nav_footnote_open href=${href.readerLinkDiagPreview()} htmlChars=${footnoteHtml.length}"
                            )
                            withContext(Dispatchers.Main) { onFootnoteRequested(footnoteHtml) }
                        } else {
                            Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                                "nav_resolve_start currentChapterPath=${currentChapterPath.readerLinkDiagPreview()} " +
                                    "href=${href.readerLinkDiagPreview()}"
                            )
                            val targetPage = (paginator as? BookPaginator)?.findStablePageForHref(currentChapterPath, href)
                            withContext(Dispatchers.Main) {
                                if (targetPage != null) {
                                    val targetAnchor = (paginator as? BookPaginator)?.getLocatorForPage(targetPage)
                                    val navigationEpoch = System.currentTimeMillis()
                                    localExplicitNavigationAnchor = targetAnchor
                                    localExplicitNavigationEpoch = navigationEpoch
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
                            }
                        }
                    } finally {
                        withContext(Dispatchers.Main) { isNavigatingByLink = false }
                    }
                }
            },
            onTap = onTap,
            isProUser = isProUser,
            isOss = isOss,
            onShowDictionaryUpsellDialog = onShowDictionaryUpsellDialog,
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
            pageTextureModifier = if (isPageTurnAnimationEnabled && onOverviewPageSelected == null) Modifier else textureModifier,
            pageTextureBitmap = textureBitmap,
            pageTextureAlpha = activeTextureAlpha.coerceIn(0f, 1f)
        )

        androidx.compose.animation.AnimatedVisibility(
            visible = isNavigatingByLink,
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
