package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(ExperimentalCoroutinesApi::class)
class VerticalSearchOriginTest {
    private fun placeholder(chapter: Int) = NativeVerticalFlowItem(
        "chapter-$chapter", chapter, 0, null, NativeVerticalFlowItemKind.UNLOADED_CHAPTER, 1,
    )

    @Test fun earlySearchCapturesItsOriginOnceWhenTheListArrives() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val items = mutableStateOf(emptyList<NativeVerticalFlowItem>())
            val jump = mutableStateOf<NativeSearchJump?>(NativeSearchJump(Locator(7, 0, 0)))
            val list = LazyListState(firstVisibleItemIndex = 1)
            var origin: Int? = null
            mount({ origin = rememberVerticalSearchOrigin(jump.value, items.value, list) }) { frame ->
                assertNull(origin)
                items.value = listOf(placeholder(2), placeholder(3))
                frame()
                assertEquals(3, origin)
                items.value = listOf(placeholder(2), placeholder(5))
                frame()
                assertEquals(3, origin)
                jump.value = NativeSearchJump(Locator(7, 0, 0))
                frame()
                assertEquals(5, origin)
                jump.value = null
                frame()
                assertNull(origin)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    private suspend fun TestScope.mount(content: @Composable () -> Unit, check: (() -> Unit) -> Unit) {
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
        try {
            composition.setContent(content)
            runCurrent()
            var time = 0L
            check {
                Snapshot.sendApplyNotifications()
                runCurrent()
                time += 16_000_000
                clock.sendFrame(time)
                runCurrent()
            }
        } finally {
            composition.dispose()
            recomposer.cancel()
            running.cancelAndJoin()
        }
    }
}
