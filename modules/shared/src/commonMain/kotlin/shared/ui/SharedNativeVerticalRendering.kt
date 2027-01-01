package io.github.fpqc.doxa.shared.ui

import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.eInkImageColorMatrix
import io.github.fpqc.doxa.paginatedreader.SemanticBlock
import io.github.fpqc.doxa.paginatedreader.SemanticFlexContainer
import io.github.fpqc.doxa.paginatedreader.SemanticImage
import io.github.fpqc.doxa.paginatedreader.SemanticList
import io.github.fpqc.doxa.paginatedreader.SemanticMath
import io.github.fpqc.doxa.paginatedreader.SemanticSpacer
import io.github.fpqc.doxa.paginatedreader.SemanticTable
import io.github.fpqc.doxa.paginatedreader.SemanticTextBlock
import io.github.fpqc.doxa.paginatedreader.SemanticWrappingBlock
import io.github.fpqc.doxa.paginatedreader.nativeImageContentScale
import io.github.fpqc.doxa.paginatedreader.nativeInvertColorMatrix
import io.github.fpqc.doxa.paginatedreader.nativeMathSvgDimensionDp
import io.github.fpqc.doxa.paginatedreader.pickNativeVerticalFirstTextUnit
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.reader.ReaderPage
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

internal fun ReaderPage.toNativeReaderLocator(): ReaderLocator {
    val blockPosition = firstNativeLocatorBlockPosition()
    // Field mapping lives in the shared conversion pair so pagination → canonical
    // cannot drift between the ContentBlock and SemanticBlock stacks. Null block
    // position is preserved so flow-item `withFallbacks` can still fill it.
    return io.github.fpqc.doxa.paginatedreader.buildNativeReaderLocator(
        chapterIndex = chapterIndex,
        pageIndex = pageIndex,
        startOffset = startOffset,
        endOffset = endOffset,
        blockIndex = blockPosition?.blockIndex,
        charOffset = blockPosition?.charOffset,
        textQuote = text.replace(Regex("\\s+"), " ").trim().take(160),
        cfi = blockPosition?.androidStyleCfi() ?: "desktop:$chapterIndex:$startOffset:$endOffset",
    )
}

internal data class SharedNativeLocatorBlockPosition(
    val blockIndex: Int,
    val charOffset: Int,
    val cfi: String? = null,
    val localCharOffset: Int = 0
) {
    fun androidStyleCfi(): String? {
        val base = cfi
            ?.takeIf { it.startsWith("/") }
            ?.substringBefore(':')
            ?: return null
        return "$base:${localCharOffset.coerceAtLeast(0)}"
    }
}

internal fun ReaderPage.firstNativeLocatorBlockPosition(): SharedNativeLocatorBlockPosition? {
    val blocks = semanticBlocks.flattenNativeSemanticBlocks()
    val textBlock = pickNativeVerticalFirstTextUnit(
        blocks.filterIsInstance<SemanticTextBlock>()
    ) { it.text }
    if (textBlock != null) {
        return SharedNativeLocatorBlockPosition(
            blockIndex = textBlock.blockIndex,
            charOffset = textBlock.startCharOffsetInSource,
            cfi = textBlock.cfi,
            localCharOffset = 0
        )
    }
    val firstBlock = blocks.firstOrNull() ?: return null
    return SharedNativeLocatorBlockPosition(firstBlock.blockIndex, 0, firstBlock.cfi, 0)
}

internal fun List<SemanticBlock>.flattenNativeSemanticBlocks(): List<SemanticBlock> {
    return flatMap { it.flattenNativeSemanticBlock() }
}

internal fun SemanticBlock.flattenNativeSemanticBlock(): List<SemanticBlock> {
    return when (this) {
        is SemanticList -> listOf(this) + items
        is SemanticTable -> listOf(this) + rows.flatMap { row -> row.flatMap { cell -> cell.content.flattenNativeSemanticBlocks() } }
        is SemanticFlexContainer -> listOf(this) + children.flattenNativeSemanticBlocks()
        is SemanticWrappingBlock -> listOf(this, floatedImage) + paragraphsToWrap
        is SemanticImage,
        is SemanticMath,
        is SemanticSpacer,
        is SemanticTextBlock -> listOf(this)
    }
}

@OptIn(ExperimentalEncodingApi::class)
internal fun SemanticMath.toSharedNativeSvgImage(
    fontSizeSp: Float,
    density: Density,
): SemanticImage? {
    val svg = svgContent?.takeIf { it.isNotBlank() } ?: return null
    val viewBoxSize = svgViewBox.sharedNativeSvgViewBoxSize()
    return SemanticImage(
        path = "data:image/svg+xml;base64,${Base64.Default.encode(svg.encodeToByteArray())}",
        altText = altText ?: "SVG Image",
        // px/pt/unitless resolve in dp-space as before; em/ex now resolve against
        // the ambient font via Android's own parser instead of dropping to viewBox.
        intrinsicWidth = svgWidth.sharedNativeSvgDimensionPx()
            ?: nativeMathSvgDimensionDp(svgWidth, fontSizeSp, density)
            ?: viewBoxSize?.first,
        intrinsicHeight = svgHeight.sharedNativeSvgDimensionPx()
            ?: nativeMathSvgDimensionDp(svgHeight, fontSizeSp, density)
            ?: viewBoxSize?.second,
        style = style,
        elementId = elementId,
        cfi = cfi,
        blockIndex = blockIndex
    )
}

internal fun String?.sharedNativeSvgDimensionPx(): Float? {
    val trimmed = this?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val numeric = trimmed
        .removeSuffix("px")
        .removeSuffix("PX")
        .toFloatOrNull()
        ?.takeIf { it > 0f }
    if (numeric != null) return numeric
    val pointValue = trimmed
        .removeSuffix("pt")
        .removeSuffix("PT")
        .toFloatOrNull()
        ?.takeIf { it > 0f }
    return pointValue?.let { it * 1.3333334f }
}

internal fun String?.sharedNativeSvgViewBoxSize(): Pair<Float, Float>? {
    val parts = this
        ?.trim()
        ?.split(Regex("[,\\s]+"))
        ?.mapNotNull { it.toFloatOrNull() }
        ?: return null
    if (parts.size < 4) return null
    val width = parts[2]
    val height = parts[3]
    return if (width > 0f && height > 0f) width to height else null
}

internal fun SemanticImage.sharedNativeImageContentScale(): ContentScale =
    nativeImageContentScale(style.blockStyle)

internal fun SemanticImage.sharedNativeImageColorMatrix(): FloatArray? {
    if (style.blockStyle.filter != "invert(100%)") return null
    return nativeInvertColorMatrix()
}

/**
 * The filter a native image is drawn with.
 *
 * An e-ink panel dithers any colour it is handed, so a mono profile greys the bitmap
 * itself rather than tinting the whole surface (a root colour matrix would also grey the
 * reader's chrome and the page chrome it is told to draw). Desaturation wins over the
 * book's invert filter: the image is being flattened either way, and inverting first
 * would just turn a photograph into its negative on a resting page.
 */
internal fun SemanticImage.sharedNativeImageColorFilter(eInk: Boolean = false): ColorFilter? {
    val matrix = if (eInk) eInkImageColorMatrix() else sharedNativeImageColorMatrix() ?: return null
    return ColorFilter.colorMatrix(ColorMatrix(matrix))
}
