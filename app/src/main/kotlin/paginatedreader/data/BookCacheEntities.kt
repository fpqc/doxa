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
package io.github.fpqc.doxa.paginatedreader.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

// Generations gate all artifacts. Legacy section tables remain separate from source documents.
// 48 rebuilds semantic lists whose relative sizes were cached as unresolved em values.
// 49 drops cached leading inherited from siblings or scaled against the wrong font.
// 50 adds text-decoration-line. 51 refreshes image initials, table widths and leading.
// 52 restores the authored vertical spacing of single-image paragraphs.
// 53 retains measured descent below baseline-aligned inline chapter art.
// 54 rebuilds logical sentence IDs and dependent page bindings for English cross-references.
// 55 resolves em indents at the declaring element's font size before inheritance.
// 56 drops reconstructed XHTML anchors and link states painted over chapter text.
// 57 removes reader leading recorded as publication CSS during foreground parsing.
// 58 restores body text swallowed by self-closing XHTML head elements.
// 59 rebuilds oversized headers and semantic runs spanning emoji, ruby and case boundaries.
const val LATEST_PROCESSING_VERSION = 59
// 21 retains book-local font family names on measured pages.
// 22 discards pages and counts that could place a whole chapter tail below the paper.
// 23 recomputes wrapped text below full-width floats and continuation offsets.
const val LATEST_PAGE_CACHE_VERSION = 23

@Entity(tableName = "processed_books")
data class ProcessedBook(
    @PrimaryKey
    val bookId: String,
    val processingVersion: Int,
    val totalPageCountEstimate: Int
)

@Entity(
    tableName = "anchor_index",
    primaryKeys = ["bookId", "anchorId"],
    indices = [Index(value = ["bookId", "anchorId"])]
)
data class AnchorIndexEntry(
    val bookId: String,
    val anchorId: String,
    val chapterIndex: Int,
    val blockIndex: Int
)

data class ProcessedChapter(
    val bookId: String,
    val chapterIndex: Int,
    val contentBlocksProto: ByteArray,
    val estimatedPageCount: Int,
    val styleConfigHash: Int = 0
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as ProcessedChapter
        if (bookId != other.bookId) return false
        if (chapterIndex != other.chapterIndex) return false
        if (!contentBlocksProto.contentEquals(other.contentBlocksProto)) return false
        if (estimatedPageCount != other.estimatedPageCount) return false
        if (styleConfigHash != other.styleConfigHash) return false
        return true
    }

    override fun hashCode(): Int {
        var result = bookId.hashCode()
        result = 31 * result + chapterIndex
        result = 31 * result + contentBlocksProto.contentHashCode()
        result = 31 * result + estimatedPageCount
        result = 31 * result + styleConfigHash
        return result
    }
}

/**
 * Database Entity: Stores metadata only (small size).
 */
@Entity(tableName = "processed_chapter_metadata", primaryKeys = ["book_id", "chapter_index", "style_config_hash"])
data class ProcessedChapterMetadata(
    @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "chapter_index") val chapterIndex: Int,
    @ColumnInfo(name = "estimated_page_count") val estimatedPageCount: Int,
    @ColumnInfo(name = "style_config_hash") val styleConfigHash: Int = 0
)

/**
 * Database Entity: Stores the blob data in 1MB chunks to avoid CursorWindow limits.
 */
@Entity(
    tableName = "processed_chapter_chunks",
    primaryKeys = ["book_id", "chapter_index", "style_config_hash", "chunk_index"],
    foreignKeys = [
        ForeignKey(
            entity = ProcessedChapterMetadata::class,
            parentColumns = ["book_id", "chapter_index", "style_config_hash"],
            childColumns = ["book_id", "chapter_index", "style_config_hash"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["book_id", "chapter_index", "style_config_hash"])]
)
data class ProcessedChapterChunk(
    @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "chapter_index") val chapterIndex: Int,
    @ColumnInfo(name = "style_config_hash") val styleConfigHash: Int = 0,
    @ColumnInfo(name = "chunk_index") val chunkIndex: Int,
    @ColumnInfo(name = "chunk_data", typeAffinity = ColumnInfo.BLOB) val chunkData: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as ProcessedChapterChunk
        if (bookId != other.bookId) return false
        if (chapterIndex != other.chapterIndex) return false
        if (styleConfigHash != other.styleConfigHash) return false
        if (chunkIndex != other.chunkIndex) return false
        if (!chunkData.contentEquals(other.chunkData)) return false
        return true
    }

    override fun hashCode(): Int {
        var result = bookId.hashCode()
        result = 31 * result + chapterIndex
        result = 31 * result + styleConfigHash
        result = 31 * result + chunkIndex
        result = 31 * result + chunkData.contentHashCode()
        return result
    }
}

@Entity(tableName = "configuration_cache", primaryKeys = ["bookId", "configHash"])
data class ConfigurationCache(
    val bookId: String,
    val configHash: Int,
    val chapterPageCounts: String
)

data class PageCacheEntry(
    val bookId: String,
    val configHash: Int,
    val chapterIndex: Int,
    val processingVersion: Int,
    val pageCacheVersion: Int,
    val contentVersion: Int,
    val pageCount: Int,
    val pagesProto: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as PageCacheEntry
        if (bookId != other.bookId) return false
        if (configHash != other.configHash) return false
        if (chapterIndex != other.chapterIndex) return false
        if (processingVersion != other.processingVersion) return false
        if (pageCacheVersion != other.pageCacheVersion) return false
        if (contentVersion != other.contentVersion) return false
        if (pageCount != other.pageCount) return false
        if (!pagesProto.contentEquals(other.pagesProto)) return false
        return true
    }

    override fun hashCode(): Int {
        var result = bookId.hashCode()
        result = 31 * result + configHash
        result = 31 * result + chapterIndex
        result = 31 * result + processingVersion
        result = 31 * result + pageCacheVersion
        result = 31 * result + contentVersion
        result = 31 * result + pageCount
        result = 31 * result + pagesProto.contentHashCode()
        return result
    }
}

@Entity(tableName = "page_cache_metadata", primaryKeys = ["book_id", "config_hash", "chapter_index"])
data class PageCacheMetadata(
    @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "config_hash") val configHash: Int,
    @ColumnInfo(name = "chapter_index") val chapterIndex: Int,
    @ColumnInfo(name = "processing_version") val processingVersion: Int,
    @ColumnInfo(name = "page_cache_version") val pageCacheVersion: Int,
    @ColumnInfo(name = "content_version") val contentVersion: Int,
    @ColumnInfo(name = "page_count") val pageCount: Int
)

@Entity(
    tableName = "page_cache_chunks",
    primaryKeys = ["book_id", "config_hash", "chapter_index", "chunk_index"],
    foreignKeys = [
        ForeignKey(
            entity = PageCacheMetadata::class,
            parentColumns = ["book_id", "config_hash", "chapter_index"],
            childColumns = ["book_id", "config_hash", "chapter_index"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["book_id", "config_hash", "chapter_index"])]
)
data class PageCacheChunk(
    @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "config_hash") val configHash: Int,
    @ColumnInfo(name = "chapter_index") val chapterIndex: Int,
    @ColumnInfo(name = "chunk_index") val chunkIndex: Int,
    @ColumnInfo(name = "chunk_data", typeAffinity = ColumnInfo.BLOB) val chunkData: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as PageCacheChunk
        if (bookId != other.bookId) return false
        if (configHash != other.configHash) return false
        if (chapterIndex != other.chapterIndex) return false
        if (chunkIndex != other.chunkIndex) return false
        if (!chunkData.contentEquals(other.chunkData)) return false
        return true
    }

    override fun hashCode(): Int {
        var result = bookId.hashCode()
        result = 31 * result + configHash
        result = 31 * result + chapterIndex
        result = 31 * result + chunkIndex
        result = 31 * result + chunkData.contentHashCode()
        return result
    }
}

@Entity(
    tableName = "page_index_entries",
    primaryKeys = ["book_id", "config_hash", "chapter_index", "page_in_chapter"],
    foreignKeys = [
        ForeignKey(
            entity = PageCacheMetadata::class,
            parentColumns = ["book_id", "config_hash", "chapter_index"],
            childColumns = ["book_id", "config_hash", "chapter_index"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["book_id", "config_hash", "chapter_index"])]
)
data class PageIndexEntry(
    @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "config_hash") val configHash: Int,
    @ColumnInfo(name = "chapter_index") val chapterIndex: Int,
    @ColumnInfo(name = "page_in_chapter") val pageInChapter: Int,
    @ColumnInfo(name = "first_block_index") val firstBlockIndex: Int,
    @ColumnInfo(name = "last_block_index") val lastBlockIndex: Int,
    @ColumnInfo(name = "first_text_block_index") val firstTextBlockIndex: Int?,
    @ColumnInfo(name = "first_text_char_offset") val firstTextCharOffset: Int,
    @ColumnInfo(name = "first_text_end_offset") val firstTextEndOffset: Int,
    @ColumnInfo(name = "first_cfi") val firstCfi: String?,
    @ColumnInfo(name = "anchors") val anchors: String
)
