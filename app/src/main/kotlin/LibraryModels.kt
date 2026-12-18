package io.github.fpqc.doxa

import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.shared.ReaderFeatureSurface
import io.github.fpqc.doxa.shared.ReaderPlatform
import io.github.fpqc.doxa.shared.SharedFileCapabilities

typealias AddBooksSource = io.github.fpqc.doxa.shared.AddBooksSource
typealias FileType = io.github.fpqc.doxa.shared.FileType
typealias RenderMode = io.github.fpqc.doxa.shared.RenderMode
typealias SortOrder = io.github.fpqc.doxa.shared.SortOrder
typealias ReadStatusFilter = io.github.fpqc.doxa.shared.ReadStatusFilter
typealias LibraryFilters = io.github.fpqc.doxa.shared.LibraryFilters
typealias SyncedFolder = io.github.fpqc.doxa.shared.SyncedFolder
typealias ShelfType = io.github.fpqc.doxa.shared.ShelfType

internal val ANDROID_READABLE_FILE_TYPES = SharedFileCapabilities.readableTypesFor(ReaderPlatform.ANDROID)
internal val ANDROID_SYNCABLE_FILE_TYPES = SharedFileCapabilities.syncableTypesFor(ReaderPlatform.ANDROID)
internal val COMIC_ARCHIVE_FILE_TYPES = SharedFileCapabilities.comicArchiveTypes
internal val PDF_VIEWER_FILE_TYPES = io.github.fpqc.doxa.shared.PDF_VIEWER_FILE_TYPES
internal val EPUB_READER_FILE_TYPES = io.github.fpqc.doxa.shared.EPUB_READER_FILE_TYPES

internal fun FileType.readerSurfaceOnAndroid(): ReaderFeatureSurface? {
    return SharedFileCapabilities.surfaceFor(this, ReaderPlatform.ANDROID)
}

data class Shelf(
    val id: String,
    val name: String,
    val type: ShelfType,
    val books: List<RecentFileItem>,
    val directBooks: List<RecentFileItem> = books,
    val parentShelfId: String? = null,
    val childShelfIds: List<String> = emptyList(),
    val depth: Int = 0,
    val sortKey: String = name.lowercase()
) {
    val bookCount: Int get() = books.size
    val topBook: RecentFileItem? by lazy(LazyThreadSafetyMode.NONE) { books.maxByOrNull { it.timestamp } }
    val directBookCount: Int get() = directBooks.size
    val childShelfCount: Int get() = childShelfIds.size
}
