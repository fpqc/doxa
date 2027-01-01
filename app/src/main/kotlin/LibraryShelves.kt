package io.github.fpqc.doxa

import android.content.SharedPreferences
import androidx.annotation.MainThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

    private fun dismissRenameShelfDialog() {
        applyShelf(AppShelfAction.RenameDialogChanged(null))
    }

    private fun dismissDeleteShelfDialog() {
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

    // This picker survives rotation in the ViewModel. Its draft neither drives
    // library projection nor belongs in the saved-instance-state Bundle.
    data class AddDraft(
        val shelfId: String,
        val ids: Set<String> = emptySet(),
        val saving: Boolean = false,
        val failed: Boolean = false,
        // Opening the same shelf again starts a different session.
        val session: Any = Any(),
    )

    var addDraft by mutableStateOf<AddDraft?>(null)
        private set

    private fun editableShelf(id: String) = SharedLibraryEditor.canMutateShelf(id) &&
        projected.value.shelves.any { it.id == id && it.type == ShelfType.MANUAL }

    @MainThread
    fun startAdding(shelfId: String) {
        if (addDraft == null && editableShelf(shelfId)) addDraft = AddDraft(shelfId)
    }

    @MainThread
    fun cancelAdding(owner: AddDraft) {
        if (addDraft?.session === owner.session) addDraft = null
    }

    private fun active(owner: AddDraft) = addDraft?.takeIf { it.session === owner.session && !it.saving }

    @MainThread
    fun toggleBookSelectionForAdding(owner: AddDraft, bookId: String) {
        val draft = active(owner) ?: return
        val id = bookId.trim().ifEmpty { return }
        addDraft = draft.copy(ids = if (id in draft.ids) draft.ids - id else draft.ids + id, failed = false)
    }

    @MainThread
    fun addBooksToShelf(owner: AddDraft) {
        val draft = active(owner) ?: return
        if (!editableShelf(draft.shelfId) || draft.ids.isEmpty()) return
        val writing = draft.copy(saving = true, failed = false)
        addDraft = writing
        scope.launch {
            try {
                mutations.addBooksToShelves(writing.ids, setOf(writing.shelfId))
                if (addDraft === writing) addDraft = null
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                if (addDraft === writing) addDraft = draft
                throw cancelled
            } catch (failure: Exception) {
                if (addDraft === writing) addDraft = writing.copy(saving = false, failed = true)
            }
        }
    }

    @MainThread
    fun setAddBooksSource(owner: AddDraft, source: AddBooksSource) {
        if (active(owner) == null) return
        applyShelf(AppShelfAction.AddBooksSourceChanged(source))
        prefs.saveAddBooksSource(source)
    }
}
