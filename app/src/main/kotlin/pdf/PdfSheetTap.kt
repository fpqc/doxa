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
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import io.github.fpqc.doxa.shared.pdf.PdfPageBounds
import io.github.fpqc.doxa.shared.pdf.isSharedPdfTextBoxTapHit

// The frame and finger slop around a box take precedence even in the page margin.
// Both readers supply the index used to render the sheet, including inserted pages.
internal fun handlePdfSheetTextTap(
    pageIndex: Int,
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    editing: Boolean,
    tool: InkType,
    selectedId: String?,
    boxesByPage: Map<Int, List<PdfTextBox>>,
    select: (String) -> Unit,
    create: (Int, Float, Float) -> Unit,
): Boolean {
    if (!editing || tool != InkType.TEXT || selectedId != null) return false
    if (width <= 0f || height <= 0f || !width.isFinite() || !height.isFinite() ||
        !x.isFinite() || !y.isFinite()
    ) return false
    val relX = x / width
    val relY = y / height
    val hit = boxesByPage[pageIndex].orEmpty().firstOrNull { box ->
        val bounds = box.relativeBounds
        PdfPageBounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
            .isSharedPdfTextBoxTapHit(relX, relY, width, height)
    }
    if (hit != null) {
        select(hit.id)
        return true
    }
    if (relX !in 0.1f..0.9f || relY !in 0.08f..0.92f) return false
    create(pageIndex, relX, relY)
    return true
}
