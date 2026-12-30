package io.github.fpqc.doxa.paginatedreader

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class OverviewTextLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun prefixChangesDoNotReplaceVisibleTextOrFlipThePair() {
        val view = ReadingSpreads().apply { attach(7) }
        var prefix by mutableStateOf(20)
        val frames = mutableListOf<List<Int>>()
        lateinit var pager: androidx.compose.foundation.pager.PagerState
        compose.setContent {
            pager = androidx.compose.foundation.pager.rememberPagerState(initialPage = 12) {
                view.spreadCount(prefix + 40, true)
            }
            androidx.compose.foundation.pager.HorizontalPager(state = pager) { spread ->
                val local = view.visibleBookPages(spread, prefix + 40, true).map { it - prefix }
                androidx.compose.material3.Text(local.joinToString())
                SideEffect { if (spread == pager.currentPage) frames.add(local) }
            }
        }
        for (delta in listOf(9, -4, 8, -2)) {
            compose.runOnIdle {
                prefix += delta
                view.correct(3, delta)
            }
            compose.onNodeWithText("4, 5").assertIsDisplayed()
        }
        compose.runOnIdle {
            pager.requestScrollToPage(view.settle(pager.currentPage, true))
        }
        compose.onNodeWithText("4, 5").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(frames.isNotEmpty())
            assertTrue(frames.toString(), frames.all { it == listOf(4, 5) })
        }
    }

    @Test
    fun adjacentPageKeyCannotCarryTextToTheOppositeSideDuringReflow() {
        val spreads = ReadingSpreads().apply { attach(7) }
        val pair = listOf("Left", "Right").map { Page(listOf(ParagraphBlock(AnnotatedString(it), blockIndex = 0))) }
        var start = 20
        val lookup: (Int) -> Page? = { pair.getOrNull(it - start) }
        val frames = mutableListOf<List<Page?>>()
        compose.setContent {
            val pages = spreads.visibleBookPages(10, 50, true).map { number ->
                androidx.compose.runtime.key(number) {
                    rememberPaginatedPage(number, 1, spreads, lookup, true) { page, _ -> lookup(page) }
                }
            }
            SideEffect { frames.add(pages) }
        }
        for (delta in listOf(-1, 1, 1, -1)) {
            compose.runOnIdle {
                start += delta
                spreads.correct(3, delta)
            }
        }
        compose.runOnIdle {
            assertTrue(frames.size >= 5)
            frames.forEach { assertEquals(pair, it) }
        }
    }

    @Test
    fun cachedPreviewRefreshesAcrossReflowAndBackgroundPagination() {
        fun page(label: String) = Page(listOf(ParagraphBlock(AnnotatedString(label), blockIndex = 0)))
        val original = page("original")
        val resized = page("larger text")
        val updated = page("after pagination")
        var generation by mutableStateOf(1)
        var lookup by mutableStateOf<(Int) -> Page?>({ original })
        var fresh = original
        val frames = mutableListOf<Page?>()
        val spreads = ReadingSpreads()
        var fetches = 0
        compose.setContent {
            val displayed = rememberPaginatedPage(3, generation, spreads, lookup, true) { _, _ ->
                fetches++
                fresh
            }
            SideEffect { frames.add(displayed) }
        }
        compose.runOnIdle {
            assertEquals(original, frames.first())
            frames.clear()
            fresh = resized
            lookup = { resized } // New paginator, same page and generation.
        }
        compose.runOnIdle {
            assertEquals(resized, frames.first())
            assertEquals(2, fetches)
            fresh = updated
            generation++
        }
        compose.runOnIdle {
            assertEquals(updated, frames.last())
            assertTrue(frames.none { it == null || it == original })
            assertEquals(3, fetches)
        }
    }

    @Test
    fun heldPreviewRequestsTheVisibleMissAndRestartsPrefetchWithoutReplacingThePage() {
        val spreads = ReadingSpreads()
        val ready = Page(listOf(ParagraphBlock(AnnotatedString("Ready"), blockIndex = 0)))
        val lookup: (Int) -> Page? = { null }
        var generation by mutableStateOf(1)
        var following by mutableStateOf(true)
        val fetches = mutableListOf<Pair<Int, Boolean>>()
        val frames = mutableListOf<Page?>()
        compose.setContent {
            val revision = generation
            val displayed = rememberPaginatedPage(7, revision, spreads, lookup, !following) { page, adjacent ->
                fetches.add(page to adjacent)
                if (revision == 1) null else ready
            }
            SideEffect { frames.add(displayed) }
        }
        compose.runOnIdle {
            assertEquals(listOf(7 to false), fetches)
            generation++
        }
        compose.runOnIdle {
            assertEquals(ready, frames.last())
            frames.clear()
            following = false
        }
        compose.runOnIdle {
            assertEquals(listOf(7 to false, 7 to false, 7 to true), fetches)
            assertTrue(frames.isNotEmpty() && frames.all { it === ready })
        }
    }

    @Test
    fun previewSkipsRegistrationAndRestoresHitTestingAtUnchangedSize() {
        var preview by mutableStateOf(true)
        var text by mutableStateOf(AnnotatedString("The same lines at the same size"))
        val block = ParagraphBlock(content = text, cfi = "test", blockIndex = 0)
        var registrations = 0
        compose.setContent {
            TextWithEmphasis(
                text = text,
                style = TextStyle.Default,
                pageIndex = 0,
                textMeasurer = rememberTextMeasurer(),
                onLinkClick = {},
                onGeneralTap = {},
                block = block.copy(content = text),
                highlightRanges = emptyMap(),
                userHighlights = emptyList(),
                activeSelection = null,
                onSelectionChange = {},
                onHighlightClick = { _, _ -> },
                isDarkTheme = false,
                themeBackgroundColor = Color.White,
                themeTextColor = Color.Black,
                isPreview = preview,
                cutoffDiagnosticsEnabled = false,
                onRegisterLayout = { layout, coordinates ->
                    assertTrue(coordinates.isAttached)
                    assertEquals(text.text, layout.layoutInput.text.text)
                    registrations++
                }
            )
        }
        // A different file can occupy this slot without changing the page dimensions.
        compose.onNodeWithText(text.text).assertIsDisplayed()
        compose.runOnIdle { text = AnnotatedString("Other content at the same size") }
        repeat(2) {
            compose.onNodeWithText(text.text).assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(0, registrations)
                preview = false
            }
            compose.runOnIdle {
                assertTrue(registrations > 0)
                registrations = 0
                preview = true
            }
        }
    }
}
