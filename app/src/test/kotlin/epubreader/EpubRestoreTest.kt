package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EpubRestoreTest {
    private val loading = mutableStateOf(true)

    private suspend fun ready() = awaitRestoreLayout { loading.value }

    private fun publishLayout() {
        loading.value = false
        Snapshot.sendApplyNotifications()
    }

    @Test
    fun positiveEstimateCannotSelectTheWrongChapter() = runTest {
        var chapterStart = 1202
        val resolved = async(start = CoroutineStart.UNDISPATCHED) {
            check(ready())
            chapterStart + 1
        }
        chapterStart = 1062
        publishLayout()
        assertEquals(1063, resolved.await())
    }

    @Test
    fun openingBeforeEstimatesDoesNotWaitForTimeout() = runTest {
        val result = async(start = CoroutineStart.UNDISPATCHED) { ready() }
        publishLayout()
        assertTrue(result.await())
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test
    fun warmLayoutNeedsNoFurtherUpdates() = runTest {
        publishLayout()
        assertTrue(ready())
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test
    fun replacementCancelsPendingRestore() = runTest {
        val result = async(start = CoroutineStart.UNDISPATCHED) { ready() }
        result.cancelAndJoin()
        publishLayout()
        assertTrue(result.isCancelled)
    }

    @Test
    fun unavailableLayoutRetainsBoundedFallback() = runTest {
        assertFalse(ready())
        assertEquals(5_000L, testScheduler.currentTime)
    }

    private fun paginator(total: Int = 2098) = mockk<BookPaginator> {
        every { isLoading } answers { loading.value }
        every { totalPageCount } returns total
    }

    @Test
    fun latestLocatorWinsAfterStartupAndResolvesToContainingSpread() = runTest {
        val book = paginator()
        val saved = Locator(12, 4, 2)
        var current: Locator? = null
        coEvery { book.findStablePageForLocator(saved) } returns 1063
        val result = async(start = CoroutineStart.UNDISPATCHED) {
            book.resolveRestoreDestination({ current }, { error("unexpected fallback") }, 2, true) { 1049 }
        }
        current = saved
        publishLayout()
        assertEquals(RestoreDestination(1063, 531), result.await())
    }

    @Test
    fun unresolvedLocationFallsBackToSwitchChapterBeforeInitialChapter() = runTest {
        publishLayout()
        val book = paginator()
        val saved = Locator(12, 4, 2)
        coEvery { book.findStablePageForLocator(saved) } returns null
        coEvery { book.findStableSpineStartPage(8) } returns 51
        assertEquals(RestoreDestination(51, 51),
            book.resolveRestoreDestination({ saved }, { 8 }, 2, false) { 100 })
    }

    @Test
    fun waitForTheRequestedIndexBeforeClamping() = runTest {
        publishLayout()
        val book = paginator()
        coEvery { book.findStableSpineStartPage(3) } returns 42
        val count = mutableStateOf(42)
        val result = async(start = CoroutineStart.UNDISPATCHED) {
            book.resolveRestoreDestination({ null }, { null }, 3, false) { count.value }
        }
        assertFalse(result.isCompleted)
        count.value = 43
        Snapshot.sendApplyNotifications()
        assertEquals(RestoreDestination(42, 42), result.await())
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test
    fun stalledPagerClampsOnlyTheScrollTarget() = runTest {
        publishLayout()
        val book = paginator()
        coEvery { book.findStableSpineStartPage(0) } returns 42
        assertEquals(RestoreDestination(42, 6),
            book.resolveRestoreDestination({ null }, { null }, null, false) { 7 })
        assertEquals(2_000L, testScheduler.currentTime)
    }

    @Test
    fun missingChapterAndEmptyPagerKeepCoverFallback() = runTest {
        publishLayout()
        val book = paginator(0)
        coEvery { book.findStableSpineStartPage(2) } returns null
        assertEquals(RestoreDestination(0, 0),
            book.resolveRestoreDestination({ null }, { null }, 2, true) { 0 })
    }

    @Test
    fun cancellingLocatorLookupNeverStartsFallbackOnTheOldBook() = runTest {
        publishLayout()
        val book = paginator()
        val saved = Locator(12, 4, 2)
        coEvery { book.findStablePageForLocator(saved) } coAnswers { awaitCancellation() }
        val result = async(start = CoroutineStart.UNDISPATCHED) {
            book.resolveRestoreDestination({ saved }, { null }, 2, false) { 100 }
        }
        result.cancelAndJoin()
        coVerify(exactly = 1) { book.findStablePageForLocator(saved) }
        coVerify(exactly = 0) { book.findStableSpineStartPage(any()) }
    }

    @Test
    fun missingBlockAfterResizeStaysInCurrentChapterBeforeRetryingOpeningChapter() = runTest {
        publishLayout()
        val book = paginator()
        val current = Locator(325, 7, 9)
        coEvery { book.findStablePageForLocator(current) } returns null
        coEvery { book.findStableSpineStartPage(325) } returns 1500
        assertEquals(RestoreDestination(1500, 1500),
            book.resolveRestoreDestination({ current }, { null }, 1, false) { 2098 })
        coVerify(exactly = 0) { book.findStableSpineStartPage(1) }
    }

    @Test
    fun verticalRestoreWithoutPageContentStillHasAFlowTarget() {
        val book = paginator()
        every { book.getLocatorForPage(any()) } returns null
        every { book.findChapterIndexForPage(0) } returns null
        every { book.findChapterIndexForPage(138) } returns 42
        assertEquals(Locator(0, 0, 0), book.verticalRestoreTarget(0))
        assertEquals(Locator(42, 0, 0), book.verticalRestoreTarget(138))
        val exact = Locator(42, 8, 5)
        every { book.getLocatorForPage(138) } returns exact
        assertEquals(exact, book.verticalRestoreTarget(138))
    }
}
