package io.github.fpqc.doxa.search

import android.content.Context
import io.github.fpqc.doxa.FileType
import io.github.fpqc.doxa.LibraryState
import io.github.fpqc.doxa.ReaderScreenState
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.data.RecentFileItem
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryIndexObservationTest {
    @get:Rule val temp = TemporaryFolder()
    private val book = RecentFileItem("a", "file:///a", FileType.EPUB, "a.epub", 1L)
    private val rows = MutableStateFlow(listOf(book))
    private val batches = Channel<List<String>>(Channel.UNLIMITED)

    private fun checkSearch(enabled: Boolean, check: suspend (LibraryContentSearch) -> Unit) = runBlocking {
        val context = mockk<Context>()
        every { context.filesDir } returns temp.root
        val store = mockk<AndroidBookStore>()
        every { store.getRecentFilesFlow() } returns rows
        val state = MutableStateFlow(ReaderScreenState(libraryState = LibraryState(searchInsideFiles = enabled)))
        val job = Job()
        mockkObject(GlobalSearchIndexer)
        try {
            every { GlobalSearchIndexer.enqueueBatch(context, any()) } answers {
                batches.trySend(secondArg<List<GlobalSearchIndexRequest>>().map { it.bookId }).getOrThrow()
            }
            val search = LibraryContentSearch(context, CoroutineScope(job), store, state)
            withTimeout(10_000) { check(search) }
        } finally {
            job.cancelAndJoin()
            unmockkObject(GlobalSearchIndexer)
        }
        assertEquals(0, rows.subscriptionCount.value)
    }

    @Test
    fun `enabling without UI backfills the local store on every activation`() = checkSearch(false) { search ->
        assertTrue(search.setEnabled(true))
        assertEquals(listOf("a"), batches.receive())
        assertFalse(search.setEnabled(true))
        assertTrue(search.setEnabled(false))
        rows.subscriptionCount.first { it == 0 }
        assertTrue(search.setEnabled(true))
        assertEquals(listOf("a"), batches.receive())
    }
}
