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

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import io.github.fpqc.doxa.shared.pdf.PdfSpreadLayout
import kotlinx.coroutines.launch

internal fun Modifier.fitPaginationSheet(
    density: Density,
    sheetWidth: Float,
    boxMaxWidthFloat: Float,
    boxMaxHeightFloat: Float,
    useSharedSpreadZoom: Boolean,
    realisticPageTurnActive: Boolean,
    turnPageOffset: Float,
    displayPageRatios: PdfDisplayRatios,
    pageIndex: Int,
): Modifier {
    val spreadPageWidth = with(density) {
        if (useSharedSpreadZoom) sheetWidth.toDp() else boxMaxWidthFloat.toDp()
    }
    // Fold the drawn page, not the slot: each display page uses its own
    // aspect ratio, so mixed page sizes turn with their own fitted rect.
    // A resting single page needs the full viewport for pan, zoom and hit testing.
    // Only fit its sheet while curling. Spreads have a separate row camera.
    val turnSheetSize = if (realisticPageTurnActive && (useSharedSpreadZoom || turnPageOffset != 0f)) {
        pdfPaginationTurnSheetSize(
            availableWidth = spreadPageWidth,
            availableHeight = with(density) { boxMaxHeightFloat.toDp() },
            aspectRatio = displayPageRatios[pageIndex],
        )
    } else {
        null
    }
    return then(
        when {
            turnSheetSize != null -> Modifier.size(turnSheetSize)
            useSharedSpreadZoom -> Modifier.width(spreadPageWidth).fillMaxHeight()
            else -> Modifier.fillMaxSize()
        }
    )
}

internal fun PdfViewerSurfaceState.spreadCamera(
    pageLeft: Float,
    rowWidth: Float,
    rowHeight: Float,
): () -> PdfSpreadCameraContext {
    val scale by currentActiveScale
    val offset by currentActiveOffset
    // The page's tile snapshotFlow reads the camera at draw time.
    return {
        PdfSpreadCameraContext(
            scale = scale,
            offset = offset,
            rowWidth = rowWidth,
            rowHeight = rowHeight,
            pageLeftInRow = pageLeft,
            pageTopInRow = 0f,
        )
    }
}

internal fun PdfViewerSurfaceState.turnSpread(direction: Int) {
    coroutineScope.launch {
        val current = currentPaginationDisplayPage()
        val targetPage = if (direction > 0) {
            PdfSpreadLayout.nextPageIndex(current, totalDisplayPages, pdfSpreadSettings)
        } else {
            PdfSpreadLayout.previousPageIndex(current, totalDisplayPages, pdfSpreadSettings)
        }
        animatePaginationToDisplayPage(targetPage)
    }
}
