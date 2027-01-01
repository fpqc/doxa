package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import coil3.compose.AsyncImage
import coil3.request.ImageRequest.Builder
import io.github.fpqc.doxa.epubreader.UserHighlight
import io.github.fpqc.doxa.shared.reader.SharedPlaybackFragment
import io.github.fpqc.doxa.shared.reader.paintOnlyColorOverlayText
import io.github.fpqc.doxa.shared.reader.withPlaybackFragmentBackground
import io.github.fpqc.doxa.shared.reader.withoutForegroundColorSpans
import kotlin.math.roundToInt
import timber.log.Timber

internal data class WrappingTextLayout(
    val blockIndex: Int,
    val startInParagraph: Int,
    val layout: TextLayoutResult,
    val overlayLayout: TextLayoutResult?,
    val offset: Offset,
    val textStartOffset: Int,
    val length: Int,
    val row: Int,
) {
    val regionStart get() = textStartOffset - layout.getLineStart(row)
    val top get() = offset.y + layout.getLineTop(row)
    val bottom get() = offset.y + layout.getLineBottom(row)
}

internal fun List<WrappingTextLayout>.lineAt(position: Offset): WrappingTextLayout? =
    lastOrNull { line ->
        position.x >= line.offset.x && position.x < line.offset.x + line.layout.size.width &&
            position.y >= line.top && position.y < line.bottom
    }

private fun WrappingTextLayout.urlAt(text: AnnotatedString, position: Offset) =
    text.readerUrlAnnotationAtPosition(layout, position - offset, regionStart)

// Adjacent rows share one shaped layout and one draw until a margin or the
// bottom of the float changes the translation. Never reshape individual lines.
private fun DrawScope.drawWrappedText(lines: List<WrappingTextLayout>, marks: Map<Int, WrappedLineHighlights>) {
    var index = 0
    while (index < lines.size) {
        val first = lines[index]
        var next = index + 1
        while (next < lines.size && lines[next].layout === first.layout &&
            lines[next].offset == first.offset && lines[next].row == lines[next - 1].row + 1
        ) next++
        translate(first.offset.x, first.offset.y) {
            for (i in index until next) marks[lines[i].textStartOffset]?.draw(this, first.layout)
            clipRect(left = -first.offset.x, top = first.layout.getLineTop(first.row),
                right = size.width - first.offset.x, bottom = first.layout.getLineBottom(lines[next - 1].row)) {
                drawText(first.layout, topLeft = Offset.Zero)
                first.overlayLayout?.let { drawText(it, topLeft = Offset.Zero) }
            }
            for (i in index until next) marks[lines[i].textStartOffset]?.drawNotes(this, first.layout)
        }
        index = next
    }
}

internal fun FloatWrapFlow.paintLines(
    measurer: TextMeasurer,
    text: AnnotatedString,
    overlay: AnnotatedString,
    style: TextStyle,
    density: Density,
    floatLeft: Boolean,
): List<WrappingTextLayout> {
    val lines = mutableListOf<WrappingTextLayout>()
    var overlayLayout: TextLayoutResult? = null
    layout(
        text, style, density, Float.POSITIVE_INFINITY,
        shape = { suffix, regionStyle, limits ->
            if (overlay.isNotEmpty()) {
                val start = text.length - suffix.length
                val colors = overlay.subSequence(start, overlay.length)
                overlayLayout = measurer.measure(
                    if (source.starts.binarySearch(start) >= 0) colors else colors.withoutFirstLineIndent(),
                    style = regionStyle, constraints = limits,
                )
            }
            measurer.measure(suffix, style = regionStyle, constraints = limits)
        },
        place = { start, end, paragraph, top, result, row ->
            val localStart = start - source.starts[paragraph]
            val x = if (floatLeft && top < imageHeight) imageWidth.toFloat() else 0f
            lines += WrappingTextLayout(
                blockIndex = source.paragraphs[paragraph].blockIndex,
                startInParagraph = localStart,
                layout = result,
                overlayLayout = overlayLayout,
                offset = Offset(x, top - result.getLineTop(row)),
                textStartOffset = start,
                length = end - start,
                row = row,
            )
        },
    )
    return lines
}

private fun FloatWrapText.highlighted(
    searchMark: EpubSearchMark?,
    ttsHighlightInfo: SharedPlaybackFragment?,
    searchHighlightColor: Color,
    ttsHighlightColor: Color,
): AnnotatedString {
    if (searchMark == null && ttsHighlightInfo == null) return text
    return buildAnnotatedString {
        paragraphs.forEachIndexed { index, p ->
            val searchHighlighted =
                highlightSearchMatch(p, searchMark, searchHighlightColor)
            val finalContent = searchHighlighted.withPlaybackFragmentBackground(
                fragment = ttsHighlightInfo,
                blockCfi = p.cfi,
                blockStartAbs = p.startCharOffsetInSource,
                blockLength = searchHighlighted.length,
                color = ttsHighlightColor
            )
            append(finalContent)
            if (index < paragraphs.lastIndex) append("\n\n")
        }
    }
}

@Composable
internal fun WrappingContentLayout(
    block: WrappingContentBlock,
    pageHighlights: PaginatedPageHighlights,
    onHighlightClick: (UserHighlight, Rect) -> Unit,
    textStyle: TextStyle,
    imageSizeMultiplier: Float,
    hideImages: Boolean = false,
    modifier: Modifier = Modifier,
    searchMark: EpubSearchMark?,
    ttsHighlightInfo: SharedPlaybackFragment?,
    searchHighlightColor: Color,
    ttsHighlightColor: Color,
    isDarkTheme: Boolean,
    themeBackgroundColor: Color,
    themeTextColor: Color,
    onLinkClick: (String) -> Unit,
    onGeneralTap: (Offset) -> Unit
) {
    val textMeasurer = rememberTextMeasurer()
    val source = remember(block.paragraphsToWrap) { FloatWrapText(block.paragraphsToWrap) }
    val fullText = remember(source, searchMark, ttsHighlightInfo, searchHighlightColor, ttsHighlightColor) {
        source.highlighted(searchMark, ttsHighlightInfo, searchHighlightColor, ttsHighlightColor)
    }
    val displayFullText = remember(fullText, isDarkTheme, themeBackgroundColor, themeTextColor, textStyle.color) {
        fullText.withReaderLinkDisplayStyle(
            isDarkTheme = isDarkTheme,
            themeBackgroundColor = themeBackgroundColor,
            themeTextColor = textStyle.color.takeIf { it.isSpecified } ?: themeTextColor
        )
    }
    val shapingDisplayFullText = remember(displayFullText) {
        displayFullText.withoutForegroundColorSpans()
    }
    val inkStyle = remember(displayFullText, textStyle) { displayFullText.readerInkStyle(textStyle) }
    val paintOnlyColorOverlayText = remember(displayFullText, inkStyle.color) {
        displayFullText.paintOnlyColorOverlayText(baseColor = inkStyle.color, normalizedText = shapingDisplayFullText)
    }
    val density = LocalDensity.current
    val viewConfiguration = LocalViewConfiguration.current
    var textLayouts by remember {
        mutableStateOf<List<WrappingTextLayout>>(emptyList())
    }
    val latestTextLayouts = rememberUpdatedState(textLayouts)
    val latestHighlightClick = rememberUpdatedState(onHighlightClick)
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val marks = remember(textLayouts, pageHighlights) {
        buildMap<Int, WrappedLineHighlights> {
            if (pageHighlights.highlights.isEmpty()) return@buildMap
            for (line in textLayouts) {
                WrappedLineHighlights.resolve(
                    pageHighlights, line.blockIndex, line.startInParagraph, line.length,
                    line.layout.getLineStart(line.row),
                )?.let { put(line.textStartOffset, it) }
            }
        }
    }
    val latestMarks = rememberUpdatedState(marks)
    val latestOnLinkClick = rememberUpdatedState(onLinkClick)
    val latestOnGeneralTap = rememberUpdatedState(onGeneralTap)

    Layout(content = {
        if (!hideImages) {
            AsyncImage(
                model = Builder(LocalContext.current)
                    .data(nativeVerticalImageModelData(block.floatedImage.path))
                    .build(),
                contentDescription = block.floatedImage.altText,
                contentScale = imageContentScale(block.floatedImage.style)
            )
        }
    }, modifier = modifier
        .onGloballyPositioned { coordinates = it }
        .drawWithContent {
            drawContent()
            drawWrappedText(textLayouts, marks)
        }
        .pointerInput(displayFullText, viewConfiguration.touchSlop) {
            awaitEachGesture {
                awaitReaderLinkTap(
                    source = "WrappingContentLayout:block=${block.blockIndex}",
                    urlAtPosition = { offset ->
                        latestTextLayouts.value.lineAt(offset)?.urlAt(displayFullText, offset)
                    },
                    touchSlop = viewConfiguration.touchSlop,
                    onLinkClick = { latestOnLinkClick.value(it) }
                )
            }
        }
        .pointerInput(displayFullText) {
            detectTapGestures(
                onTap = { offset ->
                    val line = latestTextLayouts.value.lineAt(offset)
                    if (line != null) {
                        val hit = latestMarks.value[line.textStartOffset]?.hit(line.layout, offset - line.offset)
                        if (hit != null) {
                            val origin = coordinates?.takeIf { it.isAttached }?.positionInWindow() ?: Offset.Zero
                            latestHighlightClick.value(hit.first, hit.second.translate(origin + line.offset))
                            return@detectTapGestures
                        }
                        val url = line.urlAt(displayFullText, offset)
                        if (url != null) {
                            latestOnLinkClick.value(url)
                            return@detectTapGestures
                        }
                    }
                    latestOnGeneralTap.value(offset)
                }
            )
        }) { measurables, constraints ->
        val maxHeight = if (constraints.hasBoundedHeight || block.expectedHeight <= 0) constraints.maxHeight
            else block.expectedHeight
        val (imageRenderWidthPx, imageRenderHeightPx) = if (hideImages) 0f to 0f else computeImageRenderSizePx(
            block.floatedImage, density, constraints.maxWidth.toFloat(), imageSizeMultiplier, maxHeight.toFloat(),
        )
        val imagePlaceable = if (!hideImages && imageRenderWidthPx > 0 && imageRenderHeightPx > 0) {
            measurables.first().measure(
                Constraints.fixed(
                    imageRenderWidthPx.roundToInt(), imageRenderHeightPx.roundToInt()
                )
            )
        } else {
            null
        }

        val effectiveImageWidth = imagePlaceable?.width ?: 0
        val effectiveImageHeight = imagePlaceable?.height ?: 0

        val flow = FloatWrapFlow(source, constraints.maxWidth, effectiveImageWidth, effectiveImageHeight)
        val layouts = flow.paintLines(
            textMeasurer, shapingDisplayFullText, paintOnlyColorOverlayText, inkStyle, density,
            floatLeft = block.floatedImage.style.float == "left",
        )
        textLayouts = layouts
        val totalHeight = flow.measuredHeight
        if (READER_LINK_DIAGNOSTICS_ENABLED && displayFullText.getStringAnnotations("URL", 0, displayFullText.length).isNotEmpty()) {
            Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                "layout_wrapping block=${block.blockIndex} layouts=${layouts.size} totalHeight=$totalHeight " +
                    displayFullText.readerAnnotatedLinkDiagSummary()
            )
        }
        layout(constraints.maxWidth, totalHeight) {
            if (imagePlaceable != null) {
                val imageX = if (block.floatedImage.style.float == "left") 0
                else constraints.maxWidth - effectiveImageWidth
                imagePlaceable.placeRelative(x = imageX, y = 0)
            }
        }
    }
}
