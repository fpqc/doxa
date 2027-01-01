package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Debug-only records for one loaded page. Layout callbacks write these outside composition. */
internal class PaginatedPageDiagnostics(
    val context: String
) {
    val signatures = mutableMapOf<String, Boolean>()
    private val renderedBlockBounds = mutableMapOf<Int, AndroidEpubRenderedBlockBounds>()

    fun observe(
        bookPageIndex: Int,
        block: ContentBlock,
        density: Density,
        pageContentBounds: AndroidEpubPageContentBounds?,
        coordinates: LayoutCoordinates
    ) {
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
            diagnosticsContext = context,
            signatureAlreadyLogged = { signature ->
                signatures[signature] == true
            },
            markSignatureLogged = { signature ->
                signatures[signature] = true
            }
        )
        if (didLogOverflow) {
            logAndroidEpubPageBlockBoundsIfNeeded(
                pageIndex = bookPageIndex,
                triggerBlock = block,
                renderedBounds = renderedBlockBounds.values,
                pageContentBounds = pageContentBounds,
                diagnosticsContext = context,
                signatureAlreadyLogged = { signature ->
                    signatures[signature] == true
                },
                markSignatureLogged = { signature ->
                    signatures[signature] = true
                }
            )
        }
        logAndroidEpubRenderedTablePageIfNeeded(
            pageIndex = bookPageIndex,
            renderedBounds = renderedBlockBounds.values,
            pageContentBounds = pageContentBounds,
            diagnosticsContext = context,
            signatureAlreadyLogged = { signature ->
                signatures[signature] == true
            },
            markSignatureLogged = { signature ->
                signatures[signature] = true
            }
        )
        logAndroidEpubRenderedPageGapIfNeeded(
            pageIndex = bookPageIndex,
            renderedBounds = renderedBlockBounds.values,
            pageContentBounds = pageContentBounds,
            diagnosticsContext = context,
            signatureAlreadyLogged = { signature ->
                signatures[signature] == true
            },
            markSignatureLogged = { signature ->
                signatures[signature] = true
            }
        )
    }
}

internal fun pageBlockDiagnostics(
    bookPageIndex: Int,
    block: ContentBlock,
    density: Density,
    pageContentBoundsProvider: () -> AndroidEpubPageContentBounds?,
    diagnostics: PaginatedPageDiagnostics?
): Modifier = Modifier.onGloballyPositioned { coordinates ->
    diagnostics?.observe(bookPageIndex, block, density, pageContentBoundsProvider(), coordinates)
    if (block.expectedHeight > 0) {
        val snippet = (block as? TextContentBlock)?.content?.text?.take(50) ?: "Non-text content"
        checkLayoutMismatch(
            blockIndex = block.blockIndex,
            blockType = block::class.simpleName
                ?: "Block",
            expectedHeight = block.expectedHeight,
            actualHeight = coordinates.size.height,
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
                if (block is TextContentBlock) {
                    if (block is ParagraphBlock || block is HeaderBlock || block is QuoteBlock || block is ListItemBlock) {
                        append(", start=")
                        append(block.startCharOffsetInSource)
                        append(", end=")
                        append(block.endCharOffsetInSource)
                    }
                    append(", chars=")
                    append(block.content.length)
                    when (block) {
                        is ParagraphBlock -> append(", textAlign=").append(block.textAlign)
                        is HeaderBlock -> append(", textAlign=").append(block.textAlign)
                        is QuoteBlock -> append(", textAlign=").append(block.textAlign)
                        else -> Unit
                    }
                }
            },
            tolerance = 2
        )
    }
}
