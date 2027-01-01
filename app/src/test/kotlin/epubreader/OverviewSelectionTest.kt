package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(ExperimentalCoroutinesApi::class)
class OverviewSelectionTest {
    private class DeferredPager : PagerState(1) {
        override var pageCount = 8
        val held = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        override suspend fun scroll(scrollPriority: MutatePriority, block: suspend ScrollScope.() -> Unit) {
            held.complete(Unit)
            withContext(NonCancellable) { release.await() }
        }
    }

    @Test fun oldOverviewCannotCloseAfterSpreadSwapEvenIfIndexStillExists() = runTest {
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
        val pager = DeferredPager()
        var twoPages by mutableStateOf(false)
        var selection: ((Int) -> Unit)? = null
        val selected = mutableListOf<Int>()
        try {
            composition.setContent {
                val spread = twoPages
                val jump = remember(spread) { PaginatedJump(pager, true) { false } }
                selection = jump.rememberOverviewSelection(null) { selected += if (spread) it * 2 else it }
            }
            val old = requireNotNull(selection)
            old(1)
            runCurrent()
            assertTrue(pager.held.isCompleted)
            pager.pageCount = 4
            twoPages = true
            Snapshot.sendApplyNotifications()
            runCurrent()
            clock.sendFrame(16_000_000)
            runCurrent()
            val current = requireNotNull(selection)
            assertNotSame(old, current)
            pager.release.complete(Unit)
            runCurrent()
            assertTrue("old position consumed: $selected", selected.isEmpty())
            current(6)
            runCurrent()
            assertTrue(selected.isEmpty())
            current(1)
            runCurrent()
            assertEquals(listOf(2), selected)
        } finally {
            pager.release.complete(Unit)
            composition.dispose()
            recomposer.cancel()
            running.cancelAndJoin()
        }
    }
}
