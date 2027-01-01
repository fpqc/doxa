package io.github.fpqc.doxa

import android.content.SharedPreferences
import io.github.fpqc.doxa.shared.AppShelfAction
import io.github.fpqc.doxa.shared.LibraryAction as SharedLibraryAction
import io.github.fpqc.doxa.shared.LibraryMutationController
import io.github.fpqc.doxa.shared.SharedLibraryEditor
import io.github.fpqc.doxa.shared.reduce
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Shelf commands share one atomic selection with the library, including cloud-only books. */
internal class LibraryShelves(
    private val scope: CoroutineScope,
    private val prefs: SharedPreferences,
    private val mutations: LibraryMutationController,
    private val state: MutableStateFlow<ReaderScreenState>,
    private val projected: StateFlow<ReaderScreenState>,
) {
    private fun applyShelf(action: AppShelfAction, persist: Boolean = false) {
        state.update { it.copy(shelfState = it.shelfState.reduce(action)) }
        if (persist) prefs.saveLibraryLanding(state.value, projected.value)
    }

    private fun applySelection(action: SharedLibraryAction) {
        state.update { reduceLibraryAction(current = it, projectedState = projected.value, action = action) }
    }

    private fun clearBookSelection() {
        if (state.value.contextualActionItems.isNotEmpty()) applySelection(SharedLibraryAction.SelectionCleared)
    }

    fun openAddSelectedToShelf(bookIds: Set<String>) {
        val sanitizedBookIds = SharedLibraryEditor.cleanBookIds(bookIds)
        if (sanitizedBookIds.isEmpty()) return
        state.update { it.copy(showAddSelectedToShelfDialogFor = sanitizedBookIds) }
    }

    fun closeAddSelectedToShelf() {
        state.update { it.copy(showAddSelectedToShelfDialogFor = emptySet()) }
    }

    fun addSelectedBooksToShelves(shelfIds: Set<String>, bookIds: Set<String>) {
        val sanitizedBookIds = SharedLibraryEditor.cleanBookIds(bookIds)
        val mutableManualShelfIds = projected.value.shelves
            .filter { shelf -> shelf.type == ShelfType.MANUAL && SharedLibraryEditor.canMutateShelf(shelf.id) }
            .mapTo(mutableSetOf()) { shelf -> shelf.id }
        val sanitizedShelfIds = shelfIds
            .mapNotNullTo(linkedSetOf()) { shelfId ->
                shelfId.trim().takeIf { it in mutableManualShelfIds }
            }
        if (sanitizedBookIds.isEmpty() || sanitizedShelfIds.isEmpty()) {
            closeAddSelectedToShelf()
            return
        }

        scope.launch {
            mutations.addBooksToShelves(sanitizedBookIds, sanitizedShelfIds)
            state.update {
                it.copy(
                    showAddSelectedToShelfDialogFor = emptySet(),
                ).withClearedLibraryBookSelection()
            }
        }
    }

    fun showCreateShelfDialog() {
        applyShelf(AppShelfAction.CreateDialogShown())
    }

    fun showCreateShelfDialogForSelectedBooks(bookIds: Set<String>) {
        val sanitizedBookIds = SharedLibraryEditor.cleanBookIds(bookIds)
        applyShelf(AppShelfAction.CreateDialogShown(sanitizedBookIds))
    }

    fun dismissCreateShelfDialog() {
        applyShelf(AppShelfAction.CreateDialogDismissed)
    }

    fun createShelf(name: String) {
        val selectedBookIds = SharedLibraryEditor.cleanBookIds(state.value.createShelfSelectedBookIds)
        scope.launch {
            mutations.createShelf(name, selectedBookIds) ?: return@launch
            if (selectedBookIds.isNotEmpty()) {
                state.update { it.withClearedLibraryBookSelection() }
            }
            dismissCreateShelfDialog()
        }
    }

    fun navigateToShelf(id: String) {
        applyShelf(AppShelfAction.ShelfOpened(id), persist = true)
    }

    fun showRenameShelfDialog(shelfId: String) {
        applyShelf(AppShelfAction.RenameDialogChanged(shelfId))
    }

    fun dismissRenameShelfDialog() {
        applyShelf(AppShelfAction.RenameDialogChanged(null))
    }

    fun showDeleteShelfDialog(shelfId: String) {
        applyShelf(AppShelfAction.DeleteDialogChanged(shelfId))
    }

    fun dismissDeleteShelfDialog() {
        applyShelf(AppShelfAction.DeleteDialogChanged(null))
    }

    fun renameShelf(shelfId: String, newName: String) {
        val cleanName = SharedLibraryEditor.cleanShelfName(newName)
        if (!SharedLibraryEditor.canMutateShelf(shelfId) || cleanName == null) {
            dismissRenameShelfDialog()
            return
        }
        scope.launch {
            mutations.renameShelf(shelfId, cleanName)
            applyShelf(AppShelfAction.ShelfRenameCompleted(shelfId), persist = true)
            dismissRenameShelfDialog()
        }
    }

    fun deleteShelf(shelfId: String) {
        if (!SharedLibraryEditor.canMutateShelf(shelfId)) {
            dismissDeleteShelfDialog()
            return
        }
        scope.launch {
            applyShelf(AppShelfAction.ShelfDeleted, persist = true)
            mutations.deleteShelf(shelfId)
        }
    }

    fun unselectShelf() {
        applyShelf(AppShelfAction.ShelfClosed, persist = true)
    }

    fun navigateBackFromShelf() {
        val currentShelf = projected.value.shelves.find { it.id == state.value.viewingShelfId }
        val parentShelfId = currentShelf?.takeIf { it.type == ShelfType.FOLDER }?.parentShelfId
        if (parentShelfId != null) {
            applyShelf(AppShelfAction.ParentShelfOpened(parentShelfId), persist = true)
        } else {
            unselectShelf()
        }
    }

    fun removeContextualItemsFromShelf() {
        val shelfId = state.value.viewingShelfId
        if (!SharedLibraryEditor.canMutateShelf(shelfId)) {
            clearBookSelection()
            return
        }
        val targetShelfId = shelfId ?: return

        val bookIdsToRemove = SharedLibraryEditor.cleanBookIds(state.value.contextualActionItems.map { it.bookId })
        if (bookIdsToRemove.isEmpty()) {
            clearBookSelection()
            return
        }

        scope.launch {
            mutations.removeBooksFromShelf(targetShelfId, bookIdsToRemove)
            clearBookSelection()
        }
    }

    fun onShelfClick(shelf: Shelf) {
        if (state.value.contextualActionShelfIds.isNotEmpty()) {
            toggleShelfSelection(shelf)
        } else {
            navigateToShelf(shelf.id)
        }
    }

    private fun toggleShelfSelection(shelf: Shelf) {
        if (shelf.type != ShelfType.MANUAL) return

        applySelection(SharedLibraryAction.ShelfSelectionToggled(shelf.id))
    }

    fun onShelfLongPress(shelf: Shelf) {
        if (shelf.type != ShelfType.MANUAL || shelf.id == "unshelved") return
        val currentSelection = state.value.contextualActionShelfIds
        if (shelf.id !in currentSelection) {
            applySelection(SharedLibraryAction.ShelfSelectionToggled(shelf.id))
        }
    }

    fun clearShelfContextualAction() {
        if (state.value.contextualActionShelfIds.isNotEmpty()) {
            applySelection(SharedLibraryAction.ShelfSelectionCleared)
        }
    }

    fun deleteSelectedShelves() {
        val shelvesToDelete = state.value.contextualActionShelfIds
            .filterTo(mutableSetOf()) { SharedLibraryEditor.canMutateShelf(it) }
        if (shelvesToDelete.isEmpty()) {
            clearShelfContextualAction()
            return
        }

        scope.launch {
            mutations.deleteShelves(shelvesToDelete)
            clearShelfContextualAction()
        }
    }

    fun showAddBooksToShelf() {
        applyShelf(AppShelfAction.AddBooksStarted(AddBooksSource.UNSHELVED), persist = true)
    }

    fun dismissAddBooksToShelf() {
        applyShelf(AppShelfAction.AddBooksDismissed, persist = true)
    }

    fun addBooksToShelf(shelfId: String) {
        val bookIdsToAdd = SharedLibraryEditor.cleanBookIds(state.value.booksSelectedForAdding)
        if (!SharedLibraryEditor.canMutateShelf(shelfId) || bookIdsToAdd.isEmpty()) {
            dismissAddBooksToShelf()
            return
        }
        scope.launch {
            mutations.addBooksToShelves(bookIdsToAdd, setOf(shelfId))
            applyShelf(AppShelfAction.AddBooksCompleted, persist = true)
        }
    }

    fun setAddBooksSource(source: AddBooksSource) {
        applyShelf(AppShelfAction.AddBooksSourceChanged(source))
        prefs.saveAddBooksSource(source)
    }

    fun toggleBookSelectionForAdding(bookId: String) {
        applyShelf(AppShelfAction.BookForAddingToggled(bookId))
    }

}

internal fun ReaderScreenState.withClearedLibraryBookSelection(): ReaderScreenState {
    return copy(
        libraryState = libraryState.reduce(SharedLibraryAction.SelectionCleared),
        contextualActionItems = emptySet(),
    )
}
