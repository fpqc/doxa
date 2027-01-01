package io.github.fpqc.doxa.epubreader

import android.content.ContextWrapper
import android.content.SharedPreferences
import android.media.AudioManager
import android.view.KeyEvent
import android.view.View
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.platform.app.InstrumentationRegistry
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

    @Test fun searchChildKeepsVolumeKeysOutOfPageNavigationUntilSearchCloses() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // Override only the read. Never change or restore a user's preferences.
        val prefs = EpubReaderReadingPrefsState(object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                val store = super.getSharedPreferences(name, mode)
                return object : SharedPreferences by store {
                    override fun getBoolean(key: String?, defValue: Boolean) =
                        key == "volume_scroll_enabled" || store.getBoolean(key, defValue)
                }
            }
        })
        assertTrue(prefs.volumeScrollEnabled)
        val searching = mutableStateOf(true)
        val turns = mutableListOf<Int>()
        val received = mutableListOf<Pair<Int, Int>>()
        lateinit var composeView: View
        ui.setContent {
            composeView = LocalView.current
            val input = remember { renderState() }.pageInput(
                remember { FocusRequester() }, rememberPagerState(initialPage = 1) { 4 },
                remember { EpubReaderVerticalScrollRequests() }, prefs, rememberEpubReaderNavigationState(),
                searching = searching.value, readingAloud = false, browse = {},
                turn = { destination, _ -> turns += destination },
            )
            Box(Modifier.fillMaxSize().onKeyEvent {
                received += it.nativeKeyEvent.keyCode to it.nativeKeyEvent.action
                true
            }) {
                Box(Modifier.fillMaxSize().then(input)) {
                    if (searching.value) {
                        // Focus stays in the child after the keyboard disappears.
                        val child = remember { FocusRequester() }
                        Box(Modifier.fillMaxSize().testTag("search").focusRequester(child).focusable())
                        LaunchedEffect(child) { child.requestFocus() }
                    }
                }
            }
        }

        val keys = listOf(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_UP)
        fun dispatch() = ui.runOnIdle {
            check(!requireNotNull(context.getSystemService(AudioManager::class.java)).isMusicActive) {
                "Pause external audio to exercise volume navigation"
            }
            // Dispatch only into the Compose view. Nothing enters the system input queue.
            for (key in keys) for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                assertTrue(composeView.dispatchKeyEvent(KeyEvent(action, key)))
            }
        }

        ui.onNodeWithTag("search").assertIsFocused()
        dispatch()
        val events = keys.flatMap { listOf(it to KeyEvent.ACTION_DOWN, it to KeyEvent.ACTION_UP) }
        ui.runOnIdle {
            assertEquals(events, received)
            assertTrue(turns.isEmpty())
            searching.value = false
        }
        dispatch()
        ui.runOnIdle {
            assertEquals(events, received)
            assertEquals(listOf(2, 0), turns)
        }
    }

    // Only partial drags on page zero. No publication, audio service or saved settings.
    private fun renderState() = EpubRenderState(
        mutableStateOf(ReaderBookReplacementPreferences()), androidx.compose.runtime.mutableIntStateOf(0),
        EpubHighlightPalette(emptyList()) {}, mutableStateOf(RenderMode.PAGINATED),
        EpubLayoutSession(SourceLanding(null), null), mutableStateOf(null),
        mutableStateOf(0), mutableStateOf(null), mutableStateOf(0f), mutableStateOf(0),
        mutableStateOf(null), mutableStateOf(0L), mutableStateOf(false),
    )
}
