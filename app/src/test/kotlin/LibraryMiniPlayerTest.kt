package io.github.fpqc.doxa

import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import io.github.fpqc.doxa.audiobook.BookTtsListeningProgressEntity
import io.github.fpqc.doxa.data.RecentFileItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryMiniPlayerTest {
    private class CountedRows<T>(private val rows: List<T>) : AbstractList<T>() {
        var reads = 0
        override val size get() = rows.size
        override fun get(index: Int): T = rows[index].also { reads++ }
    }

    @Test fun progressTicksReuseRowsButSwitchingBooksAndReplacingMetadataRefreshThePlayer() = runTest {
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + clock)
        val composition = Composition(object : AbstractApplier<Unit>(Unit) {
            override fun insertTopDown(index: Int, instance: Unit) {}
            override fun insertBottomUp(index: Int, instance: Unit) {}
            override fun move(from: Int, to: Int, count: Int) {}
            override fun remove(index: Int, count: Int) {}
            override fun onClear() {}
        }, recomposer)
        val running = launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        var time = 0L
        fun frame() {
            Snapshot.sendApplyNotifications()
            runCurrent()
            time += 16_000_000
            clock.sendFrame(time)
            runCurrent()
        }
        val first = RecentFileItem("a", null, FileType.EPUB, "First", 1L)
        val second = first.copy(bookId = "b", displayName = "Second")
        val original = CountedRows(listOf(first, second))
        var books by mutableStateOf<List<RecentFileItem>>(original)
        val saved = BookTtsListeningProgressEntity("b", progressPercent = 10f)
        val checkpoints = CountedRows(listOf(saved))
        var live by mutableStateOf(saved.copy(bookId = "a", progressPercent = 80f))
        var id by mutableStateOf("b")
        var chapter by mutableStateOf("One")
        var item: AudiobookUiItem? = null
        try {
            composition.setContent {
                item = rememberNarratedBook(books, checkpoints, id, live, chapter, "Publisher")
            }
            // A previous book's late checkpoint must not appear on this one.
            assertEquals(0.10f, requireNotNull(item).progress, 0.001f)
            val reads = original.reads
            val checkpointReads = checkpoints.reads
            assertTrue(reads > 0 && checkpointReads > 0)
            for (percent in 11..20) {
                live = saved.copy(progressPercent = percent.toFloat())
                frame()
                assertEquals(percent / 100f, requireNotNull(item).progress, 0.001f)
            }
            chapter = "Two"
            frame()
            assertEquals("Two", item?.chapter)
            assertEquals("Publisher", item?.narrator)
            assertEquals(reads, original.reads)
            assertEquals(checkpointReads, checkpoints.reads)

            id = "a"
            frame()
            assertSame(first, item?.sourceBook)
            assertEquals(0f, requireNotNull(item).progress, 0.001f)
            books = listOf(first.copy(displayName = "Updated"))
            frame()
            assertEquals("Updated", item?.title)
            books = emptyList()
            frame()
            assertNull(item)
        } finally {
            composition.dispose()
            recomposer.cancel()
            running.cancelAndJoin()
        }
    }
}
