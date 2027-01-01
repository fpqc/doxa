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

package io.github.fpqc.doxa.pdf

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.pdf.calculatePdfVerticalPageLayoutPx
import io.github.fpqc.doxa.shared.pdf.pdfVerticalPageGapDp

/**
 * Largest height a single page item may request. Compose packs both constraint dimensions
 * into 31 bits and treats any value >= 262143 as unrepresentable, so measuring a page
 * taller than this throws "Can't represent a ... in Constraints" from the measure pass.
 * A malformed PDF (e.g. a page whose width/height ratio is ~1/775) can produce such a
 * height, and one bad page must not crash the whole reader.
 */
private const val MAX_PAGE_ITEM_HEIGHT_PX = 262_142

internal class PdfVerticalLayout(
    val pages: List<PdfPageLayout>,
    val positions: List<PdfVerticalPagePosition>,
    val totalHeight: Float,
    val fit: Float,
    val dividerHeight: Int,
)

@Composable
internal fun rememberPdfVerticalLayout(
    ratios: List<Float>,
    constraints: Constraints,
    density: Density,
    showPageGap: Boolean,
): PdfVerticalLayout {
    val gap = with(density) { pdfVerticalPageGapDp(showPageGap, 8.dp).roundToPx().coerceAtLeast(0) }
    return remember(ratios, constraints.maxWidth, constraints.maxHeight, density, gap) {
        val verticalLayout = calculatePdfVerticalPageLayoutPx(
            pageAspectRatios = ratios,
            viewportWidthPx = constraints.maxWidth,
            viewportHeightPx = constraints.maxHeight,
            pageGapPx = gap,
            maxPageHeightPx = MAX_PAGE_ITEM_HEIGHT_PX
        )

        val pages = verticalLayout.pages.map { page ->
            PdfPageLayout(
                index = page.pageIndex,
                yPx = page.topPx,
                heightPx = page.heightPx,
                widthPx = page.widthPx,
                widthDp = with(density) { page.widthPx.toDp() },
                heightDp = with(density) { page.heightPx.toDp() }
            )
        }
        val positions = pages.map { PdfVerticalPagePosition(it.index, it.y, it.height) }
        val fit = pdfVerticalFitZoomScale(
            pageAspectRatios = ratios,
            viewportWidthPx = constraints.maxWidth.toFloat(),
            viewportHeightPx = constraints.maxHeight.toFloat(),
        )
        PdfVerticalLayout(pages, positions, verticalLayout.totalHeightPx.toFloat(), fit, gap)
    }
}
