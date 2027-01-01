package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.paginatedreader.ReadingSpreads
import io.github.fpqc.doxa.shared.ReaderBookReplacementPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SpreadDragSyncTest {
    @get:Rule val ui = createComposeRule()

    @Test fun spreadReplacementWhileDownReleasesSyncOnceAndNextDragStillWorks() {
        val spread = mutableStateOf(false)
        val sync = ReadAloudSyncController().apply { dispatch(SyncEvent.Enable(true, true)) }
        val actions = mutableListOf<SyncAction>()
        lateinit var pager: PagerState
        ui.setContent {
            val twoPages = spread.value
            pager = rememberPagerState { if (spread.value) 4 else 8 }
            val jump = remember(pager, twoPages) { PaginatedJump(pager, true) { false } }
            val viewport = EpubViewport(
                remember { renderState() }, remember { EpubReaderVerticalScrollRequests() },
                pager, jump, remember { ReadingSpreads() }, twoPages, remember { mutableStateOf(null) },
            )
            rememberManualPageTurns(viewport, jump, null, sync, { actions += sync.dispatch(it) }, {}) { true }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                HorizontalPager(state = pager, modifier = Modifier.fillMaxSize().testTag("pages")) {
                    Box(Modifier.fillMaxSize())
                }
            }
        }

        val pages = ui.onNodeWithTag("pages")
        fun hold() {
            pages.performTouchInput {
                down(center)
                moveBy(Offset(-width * .10f, 0f), 50L)
                moveBy(Offset(-width * .08f, 0f), 50L)
            }
            ui.waitUntil(5_000) { sync.state.phase is SyncPhase.Turning }
            ui.runOnIdle { assertTrue(pager.isScrollInProgress) }
        }
        fun release() {
            pages.performTouchInput {
                // Sample a nearly stationary finger so this partial drag cannot fling.
                moveBy(Offset(1f, 0f), 250L)
                moveBy(Offset(1f, 0f), 32L)
                up()
            }
            ui.waitUntil(5_000) { !pager.isScrollInProgress && sync.state.phase is SyncPhase.Playing }
            ui.runOnIdle { assertEquals(0, pager.settledPage) }
        }

        hold()
        ui.runOnIdle {
            assertEquals(listOf(SyncAction.Silence), actions)
            spread.value = true
        }
        ui.waitUntil(5_000) { sync.state.phase is SyncPhase.Playing }
        val once = listOf(SyncAction.Silence, SyncAction.Resume)
        ui.runOnIdle {
            assertEquals(4, pager.pageCount)
            assertEquals(once, actions)
        }
        release()
        ui.runOnIdle { assertEquals(once, actions) }
        hold()
        release()
        ui.runOnIdle { assertEquals(once + once, actions) }
    }

    // Only partial drags on page zero. No publication, audio service or saved settings.
    private fun renderState() = EpubRenderState(
        mutableStateOf(ReaderBookReplacementPreferences()), mutableStateOf(0),
        EpubHighlightPalette(emptyList()) {}, mutableStateOf(RenderMode.PAGINATED),
        EpubLayoutSession(SourceLanding(null), null), mutableStateOf(null),
        mutableStateOf(0), mutableStateOf(null), mutableStateOf(0f), mutableStateOf(0),
        mutableStateOf(null), mutableStateOf(0L), mutableStateOf(false),
    )
}
