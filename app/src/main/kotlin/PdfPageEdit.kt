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
package io.github.fpqc.doxa

import io.github.fpqc.doxa.MainViewModel.PageModificationResult
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import io.github.fpqc.doxa.pdf.data.VirtualPage
import io.github.fpqc.doxa.pdf.remapPdfAnnotationsForLayoutChange
import io.github.fpqc.doxa.pdf.remapPdfBookmarksJsonForLayoutChange
import io.github.fpqc.doxa.shared.isEmptyJsonPayload
import timber.log.Timber

/** Display edits only change the virtual layout. The source PDF stays untouched. */
internal sealed interface PdfPageEdit {
    data class Insert(val index: Int, val blank: VirtualPage.BlankPage) : PdfPageEdit
    data class Remove(val index: Int) : PdfPageEdit
}

internal inline fun PdfPageEdit.applyTo(
    layout: List<VirtualPage>,
    annotations: Map<Int, List<PdfAnnotation>>,
    bookmarks: String,
    persistedBookmarks: () -> String?,
    saveLayout: (List<VirtualPage>) -> Unit,
): PageModificationResult {
    val updated = when (this) {
        is PdfPageEdit.Insert -> layout.toMutableList().apply { add(index.coerceIn(0, size), blank) }
        is PdfPageEdit.Remove -> {
            if (index !in layout.indices) return PageModificationResult(layout, annotations, bookmarks)
            layout.toMutableList().apply { removeAt(index) }
        }
    }
    val remapped = remapPdfAnnotationsForLayoutChange(layout, updated, annotations)

    // An empty snapshot can mean the reader has not loaded bookmarks yet. As before,
    // prefer the stored row in that case, even if a pending delete-all has not landed.
    val input = if (isEmptyJsonPayload(bookmarks)) {
        runCatching { persistedBookmarks() }.getOrNull() ?: bookmarks
    } else bookmarks
    val shifted = try {
        remapPdfBookmarksJsonForLayoutChange(layout, updated, input)
    } catch (e: Exception) {
        Timber.e(e, "Error shifting bookmarks")
        bookmarks
    }
    saveLayout(updated)
    return PageModificationResult(updated, remapped, shifted)
}
