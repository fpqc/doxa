package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest.Builder
import coil3.request.crossfade
import io.github.fpqc.doxa.R

/** The paginator reserves the slot even when a list continuation has no marker. */
@Composable
internal fun PageListMarker(block: ListItemBlock, textStyle: TextStyle) {
    val slot = Modifier.width(NATIVE_LIST_MARKER_AREA_WIDTH_DP.dp)
        .padding(end = NATIVE_LIST_MARKER_END_PADDING_DP.dp)
    val image = block.itemMarkerImage
    val label = block.itemMarker
    when {
        image != null -> {
            val context = LocalContext.current
            val request = remember(context, image) {
                Builder(context).data(nativeVerticalImageModelData(image)).crossfade(true).build()
            }
            val height = with(LocalDensity.current) { nativeListMarkerImageSizeSp(textStyle.fontSize.value).sp.toDp() }
            AsyncImage(
                model = request,
                contentDescription = stringResource(R.string.content_desc_list_item_marker),
                modifier = slot.height(height),
                alignment = Alignment.CenterEnd,
                contentScale = ContentScale.FillHeight,
            )
        }
        !label.isNullOrEmpty() -> Text(label, style = textStyle.copy(textAlign = TextAlign.End), modifier = slot)
        else -> Spacer(slot)
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun PageFlexLayout(
    block: FlexContainerBlock,
    paddingModifier: Modifier,
    content: @Composable (ContentBlock) -> Unit,
) {
    // Reserve the same child margins used by the paginator, including plain
    // wrappers with publisher paragraph spacing.
    val flexChildren = block.childrenWithFlexMargins()

    @Composable
    fun renderFlexChild(childBlock: ContentBlock) {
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
            content(childBlock)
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
