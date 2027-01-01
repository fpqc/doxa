package io.github.fpqc.doxa

import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.shared.LibraryAction as SharedLibraryAction
import io.github.fpqc.doxa.shared.reduce
import io.github.fpqc.doxa.shared.toggleSelection

internal fun reduceLibraryAction(
    current: ReaderScreenState,
    projectedState: ReaderScreenState,
    action: SharedLibraryAction,
): ReaderScreenState {
    val selectedIds = current.contextualActionItems.mapTo(linkedSetOf()) { it.bookId }
    val reduced = current.libraryState.copy(
        selectedBookIds = selectedIds,
        selectedShelfIds = current.contextualActionShelfIds,
    ).reduce(action)
    return current.copy(
        libraryState = reduced,
        contextualActionItems = resolveSelection(current, projectedState, selectedIds, reduced.selectedBookIds),
        contextualActionShelfIds = reduced.selectedShelfIds,
    )
}

internal fun togglePinsForSelectedBooks(
    current: ReaderScreenState,
    isHome: Boolean,
): ReaderScreenState {
    val selectedIds = current.contextualActionItems.mapTo(linkedSetOf()) { it.bookId }
    if (selectedIds.isEmpty()) return current
    val reduced = current.pinState.toggleSelection(selectedIds, isHome)
    return current.withClearedLibraryBookSelection(pins = reduced)
}

internal fun replaceBookSelectionWithVisibleBooks(
    current: ReaderScreenState,
    projectedState: ReaderScreenState,
    visibleBooks: Collection<RecentFileItem>,
): ReaderScreenState {
    val visibleIds = visibleBooks.mapTo(linkedSetOf()) { it.bookId }
    val selectedIds = current.contextualActionItems.mapTo(linkedSetOf()) { it.bookId }
    val action = if (visibleIds.isNotEmpty() && selectedIds.containsAll(visibleIds)) {
        SharedLibraryAction.SelectionCleared
    } else {
        SharedLibraryAction.BookSelectionReplaced(visibleIds)
    }
    return reduceLibraryAction(current, projectedState, action)
}

// Preserve the last projected item for each new ID and prefer already selected
// snapshots, including cloud-only books absent from a refreshed projection.
private fun resolveSelection(
    current: ReaderScreenState,
    projected: ReaderScreenState,
    selectedIds: Set<String>,
    requested: Set<String>,
): Set<RecentFileItem> {
    if (requested.isEmpty()) return emptySet()
    val byId = mutableMapOf<String, RecentFileItem>()
    if (!selectedIds.containsAll(requested)) {
        val books = projected.rawLibraryFiles.ifEmpty { current.rawLibraryFiles }
        for (book in books) {
            if (book.bookId in requested) byId[book.bookId] = book
        }
    }
    for (item in current.contextualActionItems) byId[item.bookId] = item
    return requested.mapNotNullTo(linkedSetOf()) { byId[it] }
}

internal fun ReaderScreenState.withClearedLibraryBookSelection(pins: AppPinState = pinState): ReaderScreenState {
    return copy(
        pinState = pins,
        libraryState = libraryState.reduce(SharedLibraryAction.SelectionCleared),
        contextualActionItems = emptySet(),
    )
}

// The unified shelf renders direct members only. A closed or retired shelf
// must not fall back to the entire library when handling Select all.
internal fun ReaderScreenState.visibleShelfBooks(shelfId: String?): List<RecentFileItem> =
    shelves.firstOrNull { it.id == shelfId }?.directBooks.orEmpty()
