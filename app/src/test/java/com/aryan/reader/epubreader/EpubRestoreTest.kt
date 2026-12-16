package com.aryan.reader.epubreader

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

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
}
