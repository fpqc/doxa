package io.github.fpqc.doxa.search

import android.content.Context
import io.github.fpqc.doxa.FileType
import io.github.fpqc.doxa.LibraryState
import io.github.fpqc.doxa.ReaderScreenState
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchCoordinator
import io.github.fpqc.doxa.shared.search.SharedSearchChunk
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryContentSearchTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun `projected books are searchable and disabling search clears pending results`() = runTest {
        val context = mockk<Context>()
        every { context.filesDir } returns temp.root
        SharedGlobalSearchCoordinator(GlobalSearchFileStorage.fromFilesDir(temp.root)).upsertBookChunks(
            "book", "10:20", listOf(SharedSearchChunk(chunkIndex = 0, text = "the harvest festival")),
        )
        val book = RecentFileItem(
            "book", "file:///test.epub", FileType.EPUB, "test.epub", 0L,
            fileSize = 10L, fileContentModifiedTimestamp = 20L,
        )
        val state = MutableStateFlow(ReaderScreenState(libraryState = LibraryState(searchInsideFiles = true)))
        val projected = MutableStateFlow(state.value.copy(rawLibraryFiles = listOf(book)))
        coroutineScope {
            LibraryContentSearch(context, this, mockk(), state).search(" harvest ", projected)
        }
        assertEquals("book", state.value.libraryState.contentSearchResults.single().bookId)
        coroutineScope {
            val search = LibraryContentSearch(context, this, mockk(), state)
            search.search("harvest", projected)
            search.setEnabled(false)
        }
        assertEquals(emptyList<Any>(), state.value.libraryState.contentSearchResults)
    }
}
