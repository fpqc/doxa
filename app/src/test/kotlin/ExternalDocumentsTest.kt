package io.github.fpqc.doxa

import android.content.SharedPreferences
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.search.LibraryContentSearch
import io.mockk.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExternalDocumentsTest {
    private val editor = mockk<SharedPreferences.Editor>(relaxed = true)
    private val prefs = mockk<SharedPreferences>()
    private val store = mockk<AndroidBookStore>()
    private val index = mockk<LibraryContentSearch>(relaxUnitFun = true)
    private val documents = mockk<ReaderDocuments>(relaxUnitFun = true)
    private val state = MutableStateFlow(ReaderScreenState())
    private val copy = "file:///private/books/copy.epub"
    private val id = "same-content"
    private val key = "pending_external_file_removals"
    private var entries = emptySet<String>()
    private var behavior = "ASK"

    init {
        every { prefs.getString("external_file_behavior", "ASK") } answers { behavior }
        every { prefs.getStringSet(key, any()) } answers { entries }
        every { prefs.edit() } returns editor
        every { editor.putStringSet(key, any()) } answers { entries = secondArg(); editor }
        every { editor.remove(key) } answers { entries = emptySet(); editor }
    }

    private fun TestScope.external() = ExternalDocuments(this, prefs, state, store, index, documents)

    @Test fun temporaryAndExistingCopiesNeverDeleteTheOriginal() = runTest {
        behavior = "DELETE"
        val files = external()
        assertFalse(files.close(id, copy))
        val temporary = files.temporary()
        assertNotEquals(id, temporary)
        assertTrue(files.close(temporary, copy))
        runCurrent()
        assertEquals(Unit, files.finished.first())
        verify { documents.close(temporary = true) }
        verify { listOf(store, index, editor) wasNot Called }
    }

    @Test fun promptRemembersExactImportedCopyAndRejectsStaleAnswer() = runTest {
        val files = external()
        files.imported(id, copy)
        assertFalse(files.close(id, copy))
        val first = checkNotNull(state.value.externalCopyPrompt)
        assertEquals(id, first.copy.bookId)
        files.answer(first, keep = true, dontAskAgain = false)
        assertNull(state.value.externalCopyPrompt)
        files.answer(first, keep = false, dontAskAgain = true)
        runCurrent()
        verify { store wasNot Called }
        verify(exactly = 0) { editor.putString(any(), any()) }
        files.imported(id, copy)
        files.close(id, copy)
        coEvery { store.retireExternalCopy(id, copy) } returns true
        val second = checkNotNull(state.value.externalCopyPrompt)
        files.answer(first, keep = false, dontAskAgain = true)
        assertEquals(second, state.value.externalCopyPrompt)
        assertTrue(entries.isEmpty())
        files.answer(second, keep = false, dontAskAgain = true)
        assertEquals("DELETE", state.value.externalFileBehavior)
        assertEquals(listOf(PendingExternalFileRemoval(id, copy)), files.pending())
        runCurrent()
        coVerify { store.retireExternalCopy(id, copy) }
        coVerify { index.remove(id) }
        assertTrue(entries.isEmpty())
    }

    @Test fun startupRetriesFailedDeletionAndRefusesUnknownOrReplacedTargets() = runTest {
        behavior = "DELETE"
        val original = external()
        original.imported(id, copy)
        entries += "legacy"
        coEvery { store.retireExternalCopy(id, copy) } throws java.io.IOException("busy") andThen false
        val restarted = external()
        restarted.recover()
        verify(exactly = 0) { documents.forgetRemoved(any()) }
        coVerify(exactly = 0) { store.retireExternalCopy(any(), any()) }
        runCurrent()
        assertEquals(listOf(PendingExternalFileRemoval(id, copy)), restarted.pending())
        restarted.recover()
        runCurrent()
        assertTrue(entries.isEmpty())
        coVerify(exactly = 2) { store.retireExternalCopy(id, copy) }
        verify { listOf(index, documents) wasNot Called }
    }

    @Test fun permanentPolicyAppliesOnlyToTheImportedUri() = runTest {
        behavior = "DELETE"
        val files = external()
        files.imported(id, copy)
        assertFalse(files.close(id, "file:///private/books/replacement.epub"))
        runCurrent()
        verify { store wasNot Called }
    }

    @Test fun startupAndReimportShareOneRemovalOfTheSameCopy() = runTest {
        behavior = "DELETE"
        val files = external()
        files.imported(id, copy)
        coEvery { store.retireExternalCopy(id, copy) } returns true
        files.recover()
        files.beforeReimport(id)
        runCurrent()
        assertTrue(entries.isEmpty())
        coVerify(exactly = 1) { store.retireExternalCopy(id, copy) }
        coVerify(exactly = 1) { index.remove(id) }
    }

    @Test fun failedCleanupDoesNotLetReimportAdoptAnAboutToBeDeletedUri() = runTest {
        behavior = "DELETE"
        val files = external()
        files.imported(id, copy)
        coEvery { store.retireExternalCopy(id, copy) } throws java.io.IOException("busy") andThen true
        assertFalse(files.beforeReimport(id))
        assertEquals(listOf(PendingExternalFileRemoval(id, copy)), files.pending())
        assertTrue(files.beforeReimport(id))
        assertTrue(entries.isEmpty())
    }

    @Test fun startupForgetsPersistedSessionOnlyAfterSuccessfulRemoval() = runTest {
        behavior = "DELETE"
        val files = external()
        files.imported(id, copy)
        coEvery { store.retireExternalCopy(id, copy) } returns true
        files.recover()
        runCurrent()
        coVerifyOrder { store.retireExternalCopy(id, copy); documents.forgetRemoved(id) }
    }

    @Test fun keepCancelsAQueuedStartupReplay() = runTest {
        behavior = "DELETE"
        val files = external()
        files.imported(id, copy)
        files.recover()
        behavior = "KEEP"
        assertFalse(files.close(id, copy))
        runCurrent()
        assertTrue(entries.isEmpty())
        verify { store wasNot Called }
    }
}
