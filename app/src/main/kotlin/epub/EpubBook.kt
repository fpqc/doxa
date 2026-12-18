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
package io.github.fpqc.doxa.epub

import android.graphics.Bitmap
import io.github.fpqc.doxa.shared.reader.plainTextCharacterCount
import io.github.fpqc.doxa.shared.reader.MobileEpubPageTarget
import io.github.fpqc.doxa.shared.reader.MobileEpubTocEntry
import io.github.fpqc.doxa.shared.reader.SharedMediaOverlayIndex
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.io.File
import io.github.fpqc.doxa.shared.reader.mobileEpubContentFilePath
import io.github.fpqc.doxa.shared.reader.isMobileEpubExtractionCacheReadable

typealias EpubTocEntry = MobileEpubTocEntry
typealias EpubPageTarget = MobileEpubPageTarget

/** Original occurrences before fragment cloning or folding. Repeated paths are significant. */
@Serializable
data class SourceSpine(
    val files: List<SourceDocument>,
    val navigation: List<EpubTocEntry>
)

/** Only for files emitted at structural boundaries by the format decoder.
 * Size-limited output parts and materialized EPUB sections are not sources. */
internal fun List<EpubChapter>.structuralSpine(): SourceSpine? {
    if (isEmpty()) return null
    return SourceSpine(
        files = mapIndexed { index, file ->
            SourceDocument(index, file.absPath, file.title, file.contentFilePath())
        },
        navigation = filter { it.isInToc }.map {
            EpubTocEntry(it.title, it.absPath, null, it.depth)
        }
    )
}

@Serializable
data class EpubBook(
    val fileName: String,
    val title: String,
    val author: String,
    val language: String,
    @Serializable(with = BitmapSerializer::class) val coverImage: Bitmap?,
    val chapters: List<EpubChapter> = emptyList(),
    val images: List<EpubImage> = emptyList(),
    val pageList: List<EpubPageTarget> = emptyList(),
    val tableOfContents: List<EpubTocEntry> = emptyList(),
    val extractionBasePath: String = "",
    val css: Map<String, String> = emptyMap(),
    @Transient
    val chaptersForPagination: List<EpubChapter> = chapters,
    val seriesName: String? = null,
    val seriesIndex: Double? = null,
    val description: String? = null,
    /**
     * EPUB 3 media overlay facts read from the OPF: which spine items narrate, narrator, durations.
     *
     * [SharedMediaOverlayIndex.EMPTY] for the overwhelming majority of books. Serialized with the
     * extracted-book cache on purpose — a narrated book re-opened from cache must still narrate.
     */
    val mediaOverlays: SharedMediaOverlayIndex = SharedMediaOverlayIndex.EMPTY,
    val sourceSpine: SourceSpine? = null,
) {
    /** Converted documents can have several storage parts. Only the canonical HTML
     * carries the original paragraph boundaries and the office outline's anchors. */
    internal fun forNativeReading(): EpubBook {
        val spine = sourceSpine ?: return this
        val file = spine.files.singleOrNull() ?: return this
        if (chapters.singleOrNull()?.contentFilePath() == file.contentPath) return this
        val document = EpubChapter(
            chapterId = file.index.toString(), absPath = file.path, title = file.title,
            htmlFilePath = file.contentPath, plainTextContent = "", htmlContent = "",
            plainTextLength = chapters.sumOf { it.plainTextCharacterCount().toLong() }
                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        )
        val documents = listOf(document)
        return copy(chapters = documents, chaptersForPagination = documents, tableOfContents = spine.navigation)
    }
}

fun epubContentFilePath(path: String): String = mobileEpubContentFilePath(path)

fun EpubChapter.contentFilePath(): String = epubContentFilePath(htmlFilePath)

fun EpubBook.hasReadableExtractedContent(): Boolean {
    val hasBasePath = extractionBasePath.isNotBlank()
    val extractionDir = File(extractionBasePath)
    val hasDirectory = hasBasePath && extractionDir.isDirectory
    return isMobileEpubExtractionCacheReadable(
        extractionBasePathPresent = hasBasePath,
        extractionDirectoryPresent = hasDirectory,
        chapterCount = chapters.size,
        extractionDirectoryHasEntries = hasDirectory && extractionDir.list()?.isNotEmpty() == true,
        allChapterFilesPresent = hasDirectory &&
            sourceSpine?.files?.all { File(extractionDir, it.contentPath).isFile } != false &&
            chapters.all { chapter ->
            File(extractionDir, chapter.contentFilePath()).isFile
        }
    )
}

internal fun SourceSpine.matches(documents: List<EpubChapter>): Boolean =
    files.size == documents.size && files.indices.all { i ->
        val file = files[i]
        val document = documents[i]
        file.index == i && file.path == document.absPath && file.contentPath == document.contentFilePath()
    }
