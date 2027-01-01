/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import kotlin.math.roundToInt

internal suspend fun measureFlexHeight(
    block: FlexContainerBlock,
    textMeasurer: TextMeasurer,
    adjustedConstraints: Constraints,
    defaultStyle: TextStyle,
    headerStyle: TextStyle,
    density: Density,
    imageSizeMultiplier: Float,
    hideImages: Boolean,
    measureFlexChild: (suspend (ContentBlock, Constraints) -> Int)?,
): Int {
    val isRow = block.style.isFlexRow
    val childrenForMeasure = block.childrenWithFlexMargins()
    // A flex child's margins are painted around it and are outside its measured height,
    // so the container has to add them back or the page reserves less room than it uses.
    fun marginPx(child: ContentBlock, pick: (BoxBorders) -> Dp): Int =
        with(density) { pick(child.style.margin).toPx().coerceAtLeast(0f).roundToInt() }
    fun verticalMarginPx(child: ContentBlock): Int =
        marginPx(child) { it.top } + marginPx(child) { it.bottom }
    // `centeredTextSafetyPaddingPx` reserves a whole line per centered block to absorb
    // Compose's centering round-off. Inside a container that is split and verified as a
    // unit that reserve multiplies by the number of children — Exhalation's copyright
    // page (19 centred lines) reserved 550px it never used, so the paginator believed
    // the page was full one third of the way down. The fragment is measured against its
    // rendered layout instead, which is the check that actually needs to hold.
    // Both verifiers still measure the complete box. Reuse only child layouts
    // measured by this chapter's provider under the same content constraints.
    suspend fun childHeightPx(child: ContentBlock): Int =
        measureFlexChild?.invoke(child, adjustedConstraints) ?: measureBlockHeight(
            child,
            textMeasurer,
            adjustedConstraints,
            defaultStyle,
            headerStyle,
            density,
            imageSizeMultiplier,
            hideImages,
            includeCenteredTextSafetyPadding = false
        )
    return if (block.style.display == "reader-chant-flow") {
        var totalHeight = 0
        var rowWidth = 0
        var rowHeight = 0
        childrenForMeasure.forEach { child ->
            val horizontalMarginPx = marginPx(child) { it.left } + marginPx(child) { it.right }
            val childWidth = chantUnitEstimatedWidthPx(child, defaultStyle, density)
                .coerceAtMost(adjustedConstraints.maxWidth) + horizontalMarginPx
            val childHeight = childHeightPx(child) +
                verticalMarginPx(child)
            if (rowWidth > 0 && rowWidth + childWidth > adjustedConstraints.maxWidth) {
                totalHeight += rowHeight
                rowWidth = 0
                rowHeight = 0
            }
            rowWidth += childWidth
            rowHeight = maxOf(rowHeight, childHeight)
        }
        totalHeight + rowHeight
    } else if (isRow) {
        childrenForMeasure.maxOfOrNull { child ->
            childHeightPx(child) +
                verticalMarginPx(child)
        } ?: 0
    } else {
        val childrenHeight = childrenForMeasure.sumOf { child ->
            childHeightPx(child) +
                verticalMarginPx(child)
        }
        val gap = block.style.flexMainAxisGap
        val gapTotal = if (gap.isSpecified && childrenForMeasure.size > 1) {
            with(density) { gap.toPx().roundToInt() } * (childrenForMeasure.size - 1)
        } else {
            0
        }
        childrenHeight + gapTotal
    }
}

internal fun chantUnitEstimatedWidthPx(block: ContentBlock, textStyle: TextStyle, density: Density): Int {
    val container = block as? FlexContainerBlock
    if (container?.style?.display == "reader-chant-nonbreaking") {
        return container.children.sumOf { chantUnitEstimatedWidthPx(it, textStyle, density) }
    }
    val textRows = container?.children.orEmpty().filterIsInstance<TextContentBlock>()
    val longest = textRows.maxOfOrNull { row ->
        val fontScale = if (row.content.spanStyles.any { it.item.fontSize.isSpecified }) 1.75f else 1f
        row.content.text.codePointCount(0, row.content.length) * fontScale
    } ?: 1f
    val fontPx = with(density) { textStyle.fontSize.toPx() }
    return (longest * fontPx * 0.68f + with(density) { 6.dp.toPx() }).roundToInt().coerceAtLeast(1)
}
