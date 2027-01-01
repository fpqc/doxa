package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest.Builder
import io.github.fpqc.doxa.shared.LocalEInkImageColorFilter
import java.io.File

internal enum class TablePlacement(val source: String) {
    PAGE("table_cell"),
    FLEX("flex_table_cell")
}

/** Created only for debug pages. Keep text traversal and padding measurements out of normal composition. */
internal class TableCutoffDiagnostics(
    private val pageBounds: () -> AndroidEpubPageContentBounds?,
    private val context: String,
    private val signatures: MutableMap<String, Boolean>
) {
    fun observe(
        pageIndex: Int,
        block: TableBlock,
        stacked: Boolean,
        rows: List<List<TableCell>>,
        rowIndex: Int,
        density: Density,
        cellIndex: Int? = null
    ): Modifier {
        val row = rows[rowIndex]
        val cell = cellIndex?.let { row[it] }
        val padding = cell?.style?.blockStyle?.padding
        val textChars = cell?.content?.sumOf { it.androidEpubTextCharCount() }
            ?: row.sumOf { item -> item.content.sumOf { it.androidEpubTextCharCount() } }
        return Modifier.onGloballyPositioned { coordinates ->
            logAndroidEpubRenderedTablePartIfNeeded(
                pageIndex = pageIndex,
                tableBlockIndex = block.blockIndex,
                partKind = if (cell == null) "row" else "cell",
                rowIndex = rowIndex,
                cellIndex = cellIndex,
                coordinates = coordinates,
                pageContentBounds = pageBounds(),
                stackRows = stacked,
                tableExpectedHeightPx = block.expectedHeight,
                rowCount = rows.size,
                textChars = textChars,
                paddingTopPx = with(density) { padding?.top?.coerceAtLeast(0.dp)?.roundToPx() ?: 0 },
                paddingBottomPx = with(density) { padding?.bottom?.coerceAtLeast(0.dp)?.roundToPx() ?: 0 },
                isLikelySpeakerCell = cell?.isLikelyDramaSpeakerCell() == true,
                diagnosticsContext = context,
                signatureAlreadyLogged = { signatures[it] == true },
                markSignatureLogged = { signatures[it] = true }
            )
        }
    }
}

internal fun TableCell.horizontalAlignment(stacked: Boolean): Alignment.Horizontal =
    if (stacked) Alignment.Start else when (style.paragraphStyle.textAlign) {
        TextAlign.Center -> Alignment.CenterHorizontally
        TextAlign.End -> Alignment.End
        else -> Alignment.Start
    }

internal fun TableCell.renderedStyle(base: TextStyle, stacked: Boolean): TextStyle {
    val style = if (isHeader) base.copy(fontWeight = FontWeight.Bold) else base
    return if (stacked) style.copy(textAlign = TextAlign.Left) else style
}

@Composable
internal fun PaginatedTable(
    block: TableBlock,
    modifier: Modifier,
    placement: TablePlacement,
    pageIndex: Int,
    textStyle: TextStyle,
    density: Density,
    imageSizeMultiplier: Float,
    hideImages: Boolean,
    isDarkTheme: Boolean,
    background: Color,
    foreground: Color,
    onLinkClick: (String) -> Unit,
    onGeneralTap: (Offset) -> Unit,
    diagnostics: TableCutoffDiagnostics? = null
) {
    Column(modifier = modifier) {
        val stacked = block.shouldStackRowsForNarrowPagination()
        val rows = if (stacked) block.rowsForNarrowPaginationLayout() else block.rows
        rows.forEachIndexed { rowIndex, row ->
            val rowModifier = diagnostics?.observe(pageIndex, block, stacked, rows, rowIndex, density)
                ?: Modifier
            ReaderTableRow(row, stacked, rowModifier) {
                row.forEachIndexed { cellIndex, cell ->
                    val style = cell.style.blockStyle
                    val padding = style.padding
                    val cellModifier = Modifier
                        .then(if (style.backgroundColor.isSpecified) Modifier.background(style.backgroundColor) else Modifier)
                        .drawCssBorders(style, density)
                        .padding(
                            start = if (stacked) 0.dp else padding.left.coerceAtLeast(0.dp),
                            top = padding.top.coerceAtLeast(0.dp),
                            end = if (stacked) 0.dp else padding.right.coerceAtLeast(0.dp),
                            bottom = if (stacked) 0.dp else padding.bottom.coerceAtLeast(0.dp)
                        )
                        .then(diagnostics?.observe(pageIndex, block, stacked, rows, rowIndex, density, cellIndex) ?: Modifier)
                    Column(
                        modifier = cellModifier.wrapContentHeight(Alignment.Top),
                        horizontalAlignment = cell.horizontalAlignment(stacked)
                    ) {
                        val cellStyle = cell.renderedStyle(textStyle, stacked)
                        val content = if (stacked) cell.contentForStackedPaginationMeasurement() else cell.content
                        content.forEach { item ->
                            when (item) {
                                is TextContentBlock -> {
                                    @Composable
                                    fun CellText(textModifier: Modifier) {
                                        LinkAwareText(
                                            text = if (stacked) item.content.withParagraphTextAlignStart() else item.content,
                                            style = if (placement == TablePlacement.PAGE && item is HeaderBlock) {
                                                cellStyle.copy(fontWeight = FontWeight.Bold)
                                            } else cellStyle,
                                            modifier = textModifier,
                                            isDarkTheme = isDarkTheme,
                                            themeBackgroundColor = background,
                                            themeTextColor = foreground,
                                            onLinkClick = onLinkClick,
                                            onGeneralTap = onGeneralTap,
                                            wrapDiagnosticsContext = "page=${pageIndex + 1} source=${placement.source} " +
                                                "tableBlock=${block.blockIndex} row=$rowIndex cell=$cellIndex cellBlock=${item.blockIndex}"
                                        )
                                    }

                                    if (placement == TablePlacement.PAGE && item is ListItemBlock) {
                                        Row(verticalAlignment = Alignment.Top) {
                                            item.itemMarker?.let { Text(it, style = cellStyle, modifier = Modifier.padding(end = 4.dp)) }
                                            CellText(Modifier.weight(1f))
                                        }
                                    } else {
                                        CellText(Modifier.fillMaxWidth())
                                    }
                                }
                                is SpacerBlock -> if (placement == TablePlacement.PAGE) {
                                    Spacer(Modifier.fillMaxWidth().height(item.height).drawCssBorders(item.style, density))
                                }
                                is ImageBlock -> if (!hideImages) {
                                    val data = when (placement) {
                                        TablePlacement.PAGE -> File(item.path)
                                        TablePlacement.FLEX -> nativeVerticalImageModelData(item.path)
                                    }
                                    AsyncImage(
                                        model = Builder(LocalContext.current).data(data).build(),
                                        contentDescription = item.altText,
                                        contentScale = imageContentScale(item.style),
                                        modifier = tableCellImageModifier(item, density, imageSizeMultiplier),
                                        colorFilter = LocalEInkImageColorFilter.current
                                    )
                                }
                                else -> Unit
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Measure each cell once at the width the paginator used. Intrinsic height
 * queries cannot measure subcomposed children such as asynchronously loaded images. */
@Composable
private fun ReaderTableRow(
    row: List<TableCell>,
    stacked: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Layout(content = content, modifier = modifier.fillMaxWidth()) { cells, constraints ->
        val widths = if (constraints.hasBoundedWidth) {
            tableCellWidthsPx(row, constraints.maxWidth, this, stacked)
        } else null
        val cellsOnPage = cells.mapIndexed { index, cell ->
            val width = widths?.get(index)
            cell.measure(constraints.copy(minWidth = width ?: 0, maxWidth = width ?: constraints.maxWidth, minHeight = 0))
        }
        val height = (cellsOnPage.maxOfOrNull { it.height } ?: 0).coerceIn(constraints.minHeight, constraints.maxHeight)
        val width = if (widths == null) cellsOnPage.sumOf { it.width } else constraints.maxWidth
        layout(width.coerceAtLeast(constraints.minWidth), height) {
            var x = 0
            cellsOnPage.forEach { cell ->
                cell.placeRelative(x, 0)
                x += cell.width
            }
        }
    }
}
