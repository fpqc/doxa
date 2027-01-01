package io.github.fpqc.doxa.paginatedreader

import android.annotation.SuppressLint
import android.os.Build
import io.github.fpqc.doxa.epubreader.ReaderExperiments
import androidx.compose.ui.unit.isSpecified
import androidx.annotation.RequiresApi
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import io.github.fpqc.doxa.shared.LocalEInkImageColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.request.ImageRequest.Builder
import coil3.request.crossfade
import io.github.fpqc.doxa.BuildConfig
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.epubreader.UserHighlight
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import timber.log.Timber
import java.io.File
import io.github.fpqc.doxa.shared.reader.SharedPlaybackFragment
import io.github.fpqc.doxa.shared.reader.withPlaybackFragmentBackground

@SuppressLint("UnusedBoxWithConstraintsScope", "BinaryOperationInTimber")
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@Composable
internal fun PaginatedPageBody(
    displayPage: Page,
    bookPageIndex: Int,
    textStyle: TextStyle,
    textMeasurer: TextMeasurer,
    imageLoader: ImageLoader,
    imageSizeMultiplier: Float,
    hideImages: Boolean,
    isDarkTheme: Boolean,
    effectiveBg: Color,
    effectiveText: Color,
    searchMark: EpubSearchMark?,
    pageSpeech: SharedPlaybackFragment?,
    wordAtPlayback: ((SharedPlaybackFragment) -> SharedPlaybackFragment)?,
    followsWords: Boolean,
    rsvpActive: Boolean,
    isPreview: Boolean,
    pageUserHighlights: PaginatedPageHighlights,
    selectionState: PageSelection,
    handleWordPress: (PaginatedSelection?) -> Unit,
    onNoteRequested: (UserHighlight?) -> Unit,
    onLinkClickCallback: (String) -> Unit,
    onGeneralTapCallback: (Offset) -> Unit,
    pageContentBoundsProvider: () -> AndroidEpubPageContentBounds?,
    diagnostics: PaginatedPageDiagnostics?
) {
    val density = LocalDensity.current
    val blockLayoutMap = selectionState.layouts
        val searchHighlightColor =
            MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
        val ttsHighlightColor = if (rsvpActive) SharedPlaybackFragment.wordColor
            else MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)

    // Vertical-rl pages render with the native tategaki engine
    // (VerticalPageContent): same layout code pagination measures
    // with, columns stacking right-to-left. Everything else
    // keeps the horizontal Compose rendering below.
    val isVerticalPage = displayPage.content.isVerticalReaderPage()
    // Keep the regular span renderer for previews, nested content, publisher
    // backgrounds and interactions where the order of paint layers matters.
    val drawSpeech = followsWords && !isVerticalPage && !isPreview &&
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
        return
    }

    @Composable
    fun PageText(block: TextContentBlock, style: TextStyle, modifier: Modifier) {
        val searchHighlighted = highlightSearchMatch(block, searchMark, searchHighlightColor)
        val speechPaint = if (drawSpeech && block is ParagraphBlock) {
            paragraphSpeechPaint(block, checkNotNull(pageSpeech), ttsHighlightColor, checkNotNull(wordAtPlayback))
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
            style = style,
            modifier = modifier,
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
            isPreview = isPreview,
            cutoffDiagnosticsEnabled = diagnostics != null,
            cutoffDiagnosticsContext = diagnostics?.context.orEmpty(),
            onRegisterLayout = { layout, coords ->
                if (block.cfi != null) {
                    blockLayoutMap["${block.cfi}_$bookPageIndex"] = Triple(layout, coords, block)
                }
            }
        )
    }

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

            val diagnosticModifier = if (BuildConfig.DEBUG) {
                pageBlockDiagnostics(bookPageIndex, block, density, pageContentBoundsProvider, diagnostics)
            } else Modifier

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
                    is ParagraphBlock -> PageText(
                        block, textStyle.copy(textAlign = block.textAlign ?: textStyle.textAlign), paddingModifier
                    )
                    is HeaderBlock -> PageText(
                        block, createHeaderTextStyle(textStyle, block.level, block.textAlign), paddingModifier
                    )
                    is QuoteBlock -> PageText(
                        block,
                        textStyle.copy(textAlign = block.textAlign ?: textStyle.textAlign),
                        paddingModifier.padding(start = 16.dp)
                    )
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
                            PageText(block, textStyle, Modifier.weight(1f))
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
                        diagnostics = diagnostics?.let {
                            TableCutoffDiagnostics(pageContentBoundsProvider, it.context, it.signatures)
                        }
                    )
                }
            }
        }
    }
}
