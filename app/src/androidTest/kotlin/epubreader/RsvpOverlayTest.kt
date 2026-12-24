package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.epub.EpubTocEntry
import io.github.fpqc.doxa.epub.SourceDocument
import io.github.fpqc.doxa.epub.SourceToc
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.reader.RsvpSettings
import io.github.fpqc.doxa.shared.reader.RsvpWord
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RsvpOverlayTest {
    @get:Rule val ui = createComposeRule()

    @Test fun detachedWindowKeepsWordAndDockFixedWhileBrowsing() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        lateinit var session: RsvpSession
        lateinit var scroll: androidx.compose.foundation.ScrollState
        var closed = false
        lateinit var pages: RsvpPages
        ui.setContent {
            MaterialTheme {
                val scope = rememberCoroutineScope()
                session = remember { RsvpSession(RsvpSettings(detached = true), {}, scope) }
                pages = remember(session) {
                    RsvpPages(session, 4, scope, { it.charOffset / 180 }, { Locator(0, 0, it * 180) })
                }
                LaunchedEffect(pages) { pages.track() }
                DisposableEffect(session) {
                    session.open(Fixture, null, 0)
                    onDispose { session.dispose() }
                }
                scroll = rememberScrollState()
                Box(Modifier.fillMaxSize().testTag("reader")) {
                    Text("The paper in this book came from an old mill. ".repeat(300),
                        Modifier.fillMaxSize().verticalScroll(scroll))
                    Slider(0.2f, {}, Modifier.align(Alignment.BottomCenter).height(56.dp).testTag("book-slider"))
                    RsvpOverlay(session, MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface,
                        56.dp, pages::step) { closed = true }
                }
            }
        }
        ui.waitUntil(10000) { session.currentWord != null }
        val play = ui.onNodeWithContentDescription(context.getString(R.string.rsvp_play))
        val dock = play.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val slider = ui.onNodeWithTag("book-slider").fetchSemanticsNode().boundsInRoot
        assertTrue(dock.bottom <= slider.top)
        ui.onNodeWithText(context.getString(R.string.rsvp_mode_letter_lock)).performClick()
        ui.onNodeWithText(context.getString(R.string.rsvp_mode_normal)).assertIsDisplayed()
        ui.onNodeWithTag("reader").performTouchInput {
            swipe(Offset(center.x, height * .22f), Offset(center.x, height * .08f), 320)
        }
        ui.runOnIdle {
            assertTrue(scroll.value > 0)
            assertEquals(0, session.currentWordIndex)
        }
        assertEquals(dock, play.fetchSemanticsNode().boundsInRoot)
        ui.onNodeWithContentDescription(context.getString(R.string.rsvp_next_chapter)).performClick()
        ui.waitUntil(5000) { session.currentWordIndex == 60 }
        ui.onNodeWithContentDescription(context.getString(R.string.rsvp_prev_chapter)).performClick()
        ui.waitUntil(5000) { session.currentWordIndex == 0 }
        ui.onNodeWithContentDescription(context.getString(R.string.rsvp_next_page)).performClick()
        ui.waitUntil(5000) { session.currentWordIndex == 30 && pages.page == 1 }
        ui.onNodeWithContentDescription(context.getString(R.string.rsvp_prev_page)).performClick()
        ui.waitUntil(5000) { session.currentWordIndex == 0 && pages.page == 0 }
        play.performClick()
        ui.waitUntil(5000) { session.currentWordIndex > 0 }
        ui.onNodeWithContentDescription(context.getString(R.string.rsvp_pause)).performClick()
        ui.onNodeWithContentDescription(context.getString(R.string.rsvp_close)).performClick()
        ui.runOnIdle { assertTrue(closed) }
    }

    private object Fixture : RsvpSpineProvider {
        override val spineCount = 1
        override suspend fun toc() = SourceToc.resolve(
            listOf(SourceDocument(0, "mill", "The old mill")),
            listOf(EpubTocEntry("Paper", "mill", null, 0), EpubTocEntry("Ink", "mill", "ink", 0)),
            emptyList()
        ) { sequenceOf("ink" to 360) }
        override suspend fun loadSpine(spineIndex: Int) = RsvpSpineLoadResult.Loaded(
            RsvpSpineData(0, List(120) { RsvpWord("paper", 1, 0, 0, it * 6, it * 6 + 5, authoredOffset = it * 6) }, "The old mill")
        )
        override suspend fun captureAuthoredOffset(locator: Locator) = locator.charOffset
        override suspend fun resolveLocator(spineIndex: Int, blockIndex: Int, charOffset: Int, authoredOffset: Int?) =
            Locator(spineIndex, blockIndex, charOffset)
        override suspend fun titleFor(spineIndex: Int, authoredOffset: Int?) = "The old mill"
        override suspend fun progressFor(spineIndex: Int, authoredOffset: Int?, isBookEnd: Boolean) = 0.2f
    }
}
