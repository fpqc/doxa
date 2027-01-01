package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import io.github.fpqc.doxa.ReaderAutoScrollSession
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.shared.ReaderLocator
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Exercise host bindings through real composition, including effect replacement and disposal. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(ExperimentalCoroutinesApi::class)
class EpubHostBindingTest {
    private class Owner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this)
    }

    @Test fun replacingLifecycleDetachesOldSavesWithoutExitingTheReader() = runTest {
        val first = Owner()
        val second = Owner()
        var owner by mutableStateOf(first)
        var surface by mutableStateOf("paged")
        val events = mutableListOf<String>()
        val scroll = ReaderAutoScrollSession(this)
        val save = CompletableDeferred<Unit>()
        first.lifecycle.currentState = Lifecycle.State.RESUMED
        mount({
            val current = surface
            ReaderPositionEffects(owner.lifecycle, this, ReaderLifecycleActions(
                followsSpeech = true,
                flush = { events += "$current $it" },
                saveSpeech = {
                    events += "saving"
                    save.await()
                    events += "saved"
                },
                locateSpeech = { events += "located" },
                cancelAutoScrollResume = { events += "closed"; scroll.stop() },
            ))
        }) { frame ->
            first.lifecycle.currentState = Lifecycle.State.STARTED
            runCurrent()
            assertEquals(listOf("located", "paged lifecycle_pause", "saving"), events)
            events.clear()

            owner = second
            frame()
            assertEquals(0, first.lifecycle.observerCount)
            assertEquals(1, second.lifecycle.observerCount)
            first.lifecycle.currentState = Lifecycle.State.CREATED
            save.complete(Unit)
            runCurrent()
            assertTrue(events.isEmpty())

            // Same owner, new surface. Disposal must use the last callbacks.
            surface = "vertical"
            frame()
            scroll.start()
            scroll.pauseTemporarily(500)
        }
        assertEquals(0, second.lifecycle.observerCount)
        advanceUntilIdle()
        assertEquals(listOf("vertical reader_dispose", "closed"), events)
        assertFalse(scroll.active)
    }

    @Test fun searchKeepsTheOverviewOriginButAcceptingAPageOrReplacingTheBookDropsIt() = runTest {
        var book by mutableStateOf("one")
        var searching by mutableStateOf(false)
        var open by mutableStateOf(true)
        var spread by mutableStateOf(false)
        var ready by mutableStateOf(false)
        val pager = object : PagerState(2) { override val pageCount = 8 }
        val viewport = mockk<EpubViewport> {
            every { paginator } returns null
            every { currentRenderMode } returns RenderMode.PAGINATED
            every { overviewPosition(2) } returns OverviewPagePosition(1, 2)
            every { spreadToBookPage(2) } returns 2
        }
        lateinit var visit: EpubOverviewVisit
        mount({
            visit = rememberEpubOverviewVisit(book, viewport, pager, spread, true, null)
            visit.returnPage(open, searching, ready)
        }) { frame ->
            assertNull(visit.overviewReturn)
            ready = true
            frame()
            val origin = requireNotNull(visit.overviewReturn)
            val history = visit.historyVisit
            searching = true
            open = false
            frame()
            assertSame(origin, visit.overviewReturn)

            spread = true
            frame()
            assertSame(origin, visit.overviewReturn)
            assertNotSame(history, visit.historyVisit)

            searching = false
            frame()
            assertNull(visit.overviewReturn)
            open = true
            frame()
            assertNotNull(visit.overviewReturn)
            searching = true
            book = "two"
            frame()
            assertNull(visit.overviewReturn)
        }
    }

    @Test fun queuedScrubSurvivesChromeChangesButCannotOutliveTheSpreadOrReader() = runTest {
        val slider = EpubSliderState()
        val pager = object : PagerState(2) { override val pageCount = 8 }
        val jump = PaginatedJump(pager, true) { false }
        val session = EpubLayoutSession(SourceLanding(null), null)
        var spread by mutableStateOf(false)
        var overview by mutableStateOf(true)
        val viewport = mockk<EpubViewport> {
            every { paginator } returns null
            every { layout } returns session
            every { currentRenderMode } returns RenderMode.PAGINATED
            every { isTwoPageSpread } answers { spread }
            every { paginatedPagerState } returns pager
            every { currentSpreadFirstBookPage() } returns 2
            every { totalBookPageCount() } returns 8
            every { nativeVerticalCurrentPage } returns 0
        }
        val jumps = mutableListOf<Int>()
        fun queue(page: Int) = slider.scrub(this, page, { ReaderLocator(pageIndex = 2) }) { target, _ ->
            jumps += target
        }
        mount({ slider.Bind(viewport, jump, interactive = true, overview = overview) }) { frame ->
            queue(4)
            overview = false
            frame()
            advanceUntilIdle()
            assertEquals(listOf(4), jumps)

            queue(6)
            spread = true
            frame()
            assertFalse(slider.isScrubbing)
            advanceUntilIdle()
            assertEquals(listOf(4), jumps)
            queue(1)
        }
        advanceUntilIdle()
        assertFalse(slider.isScrubbing)
        assertEquals(listOf(4), jumps)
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
