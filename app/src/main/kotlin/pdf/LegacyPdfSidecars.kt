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

import io.github.fpqc.doxa.pdf.data.PageLayoutRepository
import io.github.fpqc.doxa.pdf.data.PdfAnnotationRepository
import io.github.fpqc.doxa.pdf.data.PdfTextBoxRepository
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import timber.log.Timber

/** Reconcile the reader's old URI or fast ID before loading sidecars. No library row changes. */
internal class LegacyPdfSidecars(
    private val ink: PdfAnnotationRepository,
    private val richText: PdfRichTextRepository,
    private val pages: PageLayoutRepository,
    private val boxes: PdfTextBoxRepository,
) {
    suspend fun migrate(from: String, to: String) {
        if (from == to) return
        withContext(Dispatchers.IO) {
            // Preserve the existing ink eligibility rule. Absent ink can represent a deletion.
            migrateLegacySidecar(ink.getAnnotationFileForSync(from), ink.getAnnotationFileForSync(to))
            migrateLegacySidecar(richText.getFileForSync(from), richText.getFileForSync(to))
            migrateLegacySidecar(pages.getLayoutFile(from), pages.getLayoutFile(to), layout = true)
            migrateLegacySidecar(boxes.getFileForSync(from), boxes.getFileForSync(to))
        }
    }
}

internal fun migrateLegacySidecar(source: File?, target: File?, layout: Boolean = false) {
    if (source == null || target == null || !source.isFile || source == target) return
    try {
        if (target.exists()) {
            if (!target.isFile || Files.isSameFile(source.toPath(), target.toPath())) return
            val keepTarget = if (layout) {
                layoutRank(target) >= layoutRank(source)
            } else target.lastModified() > source.lastModified()
            if (keepTarget) {
                Files.delete(source.toPath())
                return
            }
        }
        // The two names belong to one app-private directory. Never unlink a good
        // destination before discovering that the source cannot be renamed.
        Files.move(source.toPath(), target.toPath(), ATOMIC_MOVE)
    } catch (failure: IOException) {
        Timber.tag("FolderAnnotationSync").w(failure, "Unable to move legacy PDF sidecar")
    }
}

private data class LayoutRank(val manual: Int, val blanks: Int, val modified: Long) : Comparable<LayoutRank> {
    override fun compareTo(other: LayoutRank) =
        compareValuesBy(this, other, LayoutRank::manual, LayoutRank::blanks, LayoutRank::modified)
}

private fun layoutRank(file: File): LayoutRank {
    val modified = file.lastModified()
    val pages = try {
        JSONArray(file.readText())
    } catch (failure: Exception) {
        Timber.tag("FolderAnnotationSync").w(failure, "Unable to score PDF layout")
        return LayoutRank(0, 0, modified)
    }
    var blanks = 0
    var manual = 0
    for (i in 0 until pages.length()) {
        val page = pages.optJSONObject(i) ?: continue
        if (page.optString("type") != "blank") continue
        blanks++
        if (page.optBoolean("manual", false)) manual++
    }
    return LayoutRank(manual, blanks, modified)
}
