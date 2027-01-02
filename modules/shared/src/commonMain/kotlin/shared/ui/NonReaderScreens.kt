package io.github.fpqc.doxa.shared.ui

import io.github.fpqc.doxa.shared.BookItem
import io.github.fpqc.doxa.shared.ReaderPlatform
import io.github.fpqc.doxa.shared.SharedReaderScreenState
import io.github.fpqc.doxa.shared.ShelfType

enum class NonReaderLibraryTab {
    BOOKS,
    SHELVES,
    SMART_SHELVES,
    TAGS,
    FOLDERS,
    UNREAD,
    IN_PROGRESS,
    COMPLETED
}

internal fun SharedReaderScreenState.visibleBooksForLibrarySelection(
    tab: NonReaderLibraryTab,
    platform: ReaderPlatform = ReaderPlatform.ANDROID
): List<BookItem> {
    return when (tab.visibleLibraryTab(platform)) {
        NonReaderLibraryTab.BOOKS,
        NonReaderLibraryTab.UNREAD,
        NonReaderLibraryTab.IN_PROGRESS,
        NonReaderLibraryTab.COMPLETED -> booksForNonReaderLibraryTab(tab, platform)
        NonReaderLibraryTab.SHELVES -> shelves
            .filter { it.type != ShelfType.FOLDER && it.type != ShelfType.TAG && it.type != ShelfType.SMART }
            .flatMap { it.books }
            .distinctBy { it.id }
        NonReaderLibraryTab.SMART_SHELVES -> shelves
            .filter { it.type == ShelfType.SMART }
            .flatMap { it.books }
            .distinctBy { it.id }
        NonReaderLibraryTab.TAGS -> shelves
            .filter { it.type == ShelfType.TAG && it.bookCount > 0 }
            .flatMap { it.books }
            .distinctBy { it.id }
        NonReaderLibraryTab.FOLDERS -> {
            val currentFolder = viewingShelfId?.let { id -> shelves.firstOrNull { it.id == id && it.type == ShelfType.FOLDER } }
            val folderShelves = currentFolder?.let(::listOf)
                ?: shelves.filter { it.type == ShelfType.FOLDER && it.parentShelfId == null }
            folderShelves.flatMap { it.books }.distinctBy { it.id }
        }
    }
}

internal enum class BookViewMode {
    COVERS,
    LIST
}
